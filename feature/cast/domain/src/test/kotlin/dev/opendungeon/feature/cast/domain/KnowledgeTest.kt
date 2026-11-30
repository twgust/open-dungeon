package dev.opendungeon.feature.cast.domain

import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tom's first night at boarding school: Ellis, his roommate, has been in the dormitory with him since the opening,
 * and Mara, the prefect, he has only heard of.
 */
class KnowledgeTest {

    private val tom = Character(
        CharacterId("tom"),
        name = "Tom Fletcher",
        properties = listOf(Property("Age", "fifteen"), Property("Gender", "boy")),
    )
    private val ellis = Character(CharacterId("ellis"), name = "Ellis Ward", properties = listOf(Property("Age", "17")))
    private val mara = Character(CharacterId("mara"), name = "Mara", role = "the prefect")
    private val dormitory = LoreCard(LoreId("dorm"), LoreKind.Place, "The dormitory")
    private val opening = BeatId("opening")
    private val night = BeatId("night")

    private val story = Story(
        id = StoryId("school"),
        setup = StorySetup(protagonist = tom, cast = listOf(ellis, mara), lore = listOf(dormitory)),
        beats = listOf(
            Beat(opening, Beat.Kind.Opening, "The dormitory smells of radiator dust."),
            Beat(night, Beat.Kind.Narration, "Lights out."),
        ),
    )

    private val log = listOf(
        LedgerOp.Scene(OpId("s1"), Source.Scraper(opening), opening, null, setOf(ellis.id)),
        LedgerOp.Scene(OpId("s2"), Source.Scraper(night), night, null, setOf(ellis.id)),
    ) + listOf(
        known("cold", "The dormitory is always cold", concerns = setOf(dormitory.id)),
        known("mara-strict", "Mara is strict", about = setOf(mara.id)),
        known("lights", "Lights go out at ten"),
    ).flatten()

    private fun known(
        id: String,
        text: String,
        about: Set<CharacterId> = emptySet(),
        concerns: Set<LoreId> = emptySet(),
        at: BeatId = opening,
        who: CharacterId = ellis.id,
    ) = listOf(
        LedgerOp.Establish(OpId("e-$id"), Source.Scraper(at), Fact(FactId(id), text, about, concerns = concerns)),
        LedgerOp.Perceive(
            OpId("p-$id"),
            Source.Scraper(at),
            Perception(PerceptionId("p-$id"), FactId(id), who, Moment.At(at), How.Witnessed),
        ),
    )

    private val stories = InMemoryStories(story)
    private val logs = InMemoryLedgers(mapOf(story.id to log))
    private val book = DefaultCastBook(DefaultStoryLedgers(stories, logs), logs, stories, Counting())

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "new-${++next}"
    }

    private suspend fun sheet(person: Character): PersonSheet =
        checkNotNull(book.person(story.id, person.id, at = null, authorView = false).first())

    private fun Knowledge.group(subject: Subject): KnowledgeGroup = groups.single { it.subject == subject }

    private val aboutTom = Subject.Person(tom.id, "Tom Fletcher", you = true, self = false)
    private val aboutMara = Subject.Person(mara.id, "Mara", you = false, self = false)

    @Test
    fun `facts are grouped by whom or what they are about, the player's character first and themselves last`() =
        runTest {
            val knows = sheet(ellis).knows

            assertEquals(
                listOf(aboutTom, aboutMara, Subject.Lore(dormitory.id, "The dormitory"), Subject.World),
                knows.groups.dropLast(1).map { it.subject },
            )
            val own = knows.groups.last()
            assertEquals(Subject.Person(ellis.id, "Ellis Ward", you = false, self = true), own.subject)
            assertTrue(own.folded)
            assertEquals(listOf("Age", "Gender"), knows.group(aboutTom).properties.map { it.property })
            assertTrue(knows.group(aboutTom).happenings.isEmpty())
        }

    @Test
    fun `within a group the newest happening comes first, and a long group shows its lead`() = runTest {
        val more = (1..6).flatMap { n ->
            known("mara-$n", "Mara did thing $n", about = setOf(mara.id), at = if (n > 3) night else opening)
        }
        logs.append(story.id, more)

        val mara = sheet(ellis).knows.group(aboutMara)

        assertEquals(FactId("mara-6"), mara.happenings.first().fact)
        assertEquals(KnowledgeLayout.LEAD, mara.lead)
        val world = sheet(ellis).knows.group(Subject.World)
        assertEquals(world.lines.size, world.lead, "a short group shows whole")
    }

    @Test
    fun `a belief the player adds is theirs alone, shown in the player's own words, and never the player's own`() =
        runTest {
            val expelled = NewKnowledge(
                "Tom was expelled from his last school",
                about = aboutTom,
                untrue = true,
                since = KnownSince.Now,
                pinned = false,
            )
            book.addKnowledge(story.id, ellis.id, expelled)
            book.addKnowledge(story.id, tom.id, expelled.copy(text = "Ellis is a vampire", about = null))

            val line = sheet(ellis).knows.group(aboutTom).happenings.single()
            assertEquals("Tom was expelled from his last school", line.text)
            assertTrue(line.untrue)
            assertEquals(Learning.Told(null), line.how)
            assertEquals(2, line.since.order)
            assertTrue(sheet(tom).knows.all.none { it.untrue })
            assertFalse(sheet(tom).canBelieve)
            assertTrue(sheet(mara).knows.all.none { it.text == line.text })
            assertTrue(sheet(mara).unaware.none { it.fact == line.fact }, "a belief never happened")
        }

    @Test
    fun `a true fact the player adds is a fact of the story that only they know, from the start when always known`() =
        runTest {
            book.addKnowledge(
                story.id,
                ellis.id,
                NewKnowledge(
                    "The radiator bangs at night",
                    Subject.Lore(dormitory.id, dormitory.name),
                    untrue = false,
                    since = KnownSince.AllAlong,
                    pinned = true,
                ),
            )

            val line = sheet(ellis).knows.group(Subject.Lore(dormitory.id, "The dormitory")).happenings.first()
            assertEquals(Learning.FromTheStart, line.how)
            assertFalse(line.untrue)
            assertTrue(line.pinned)
            assertEquals(listOf(line), sheet(ellis).knows.pinned)
            assertTrue(sheet(mara).unaware.any { it.fact == line.fact })
        }

    @Test
    fun `nothing is added in blank words or about someone not in the story`() = runTest {
        val before = logs.log(story.id).first()
        book.addKnowledge(story.id, ellis.id, NewKnowledge("  ", null, false, KnownSince.Now, false))
        book.addKnowledge(
            story.id,
            ellis.id,
            NewKnowledge("x", Subject.Person(CharacterId("ghost"), null, false, false), false, KnownSince.Now, false),
        )
        assertEquals(before, logs.log(story.id).first())
    }

    @Test
    fun `a pin is per person, comes off again, and needs the fact to be known`() = runTest {
        book.pin(story.id, ellis.id, FactId("lights"), pinned = true)
        book.pin(story.id, mara.id, FactId("lights"), pinned = true)

        assertEquals(listOf(FactId("lights")), sheet(ellis).knows.pinned.map { it.fact })
        assertTrue(sheet(mara).knows.pinned.isEmpty())

        book.pin(story.id, ellis.id, FactId("lights"), pinned = false)

        assertTrue(sheet(ellis).knows.pinned.isEmpty())
        assertNull(sheet(ellis).knows.all.firstOrNull { it.pinned })
    }
}
