package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.Audience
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
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssemblePerspectiveTest {

    private val you = Character(CharacterId("alex"), name = "Alex", features = listOf(Feature("freckles")))
    private val helga = Character(
        CharacterId("helga"),
        role = "the neighbour",
        name = "Helga Berg",
        properties = listOf(Property("Age", "seventy")),
        wants = "to know everything",
        secret = Secret.Sealed("She reads the post"),
    )
    private val pip = Character(CharacterId("pip"), name = "Pip", wants = "a dog")
    private val id = StoryId("linden")
    private val ledgers = InMemoryLedgers()
    private val assemble = DefaultAssemblePerspective(ledgers)

    private fun beat(n: Int) = BeatId("b$n")

    private fun story(vararg beats: Beat) = Story(
        id = id,
        setup = StorySetup(
            protagonist = you,
            cast = listOf(helga, pip),
            instructions = "Keep it warm.",
            essentials = "Alex woke up a girl after stealing from a fortune-teller.",
            lore = listOf(LoreCard(LoreId("fair"), LoreKind.Place, "The summer fair", "On the green")),
        ),
        beats = beats.toList(),
    )

    private suspend fun scene(n: Int, present: Set<CharacterId> = emptySet()) {
        ledgers.append(
            id,
            listOf(LedgerOp.Scene(OpId("scene-$n"), Source.Scraper(beat(n)), beat(n), null, present)),
        )
    }

    private suspend fun establish(fact: Fact, knownBy: Set<CharacterId> = emptySet()) {
        val at = fact.since
        val source = (at as? Moment.At)?.let { Source.Scraper(it.beat) } ?: Source.Player
        ledgers.append(
            id,
            listOf(LedgerOp.Establish(OpId("e-${fact.id.value}"), source, fact)) + knownBy.map { who ->
                val perception =
                    Perception(PerceptionId("p-${fact.id.value}-${who.value}"), fact.id, who, at, How.Witnessed)
                LedgerOp.Perceive(OpId(perception.id.value), source, perception)
            },
        )
    }

    private val opening = Beat(beat(1), Beat.Kind.Opening, "Sunday morning. Helga waves from her fence.")

    @Test
    fun `someone speaks from the scenes they were in, never from one they missed`() = runTest {
        val story = story(
            opening,
            Beat(beat(2), Beat.Kind.Turn, "I walk to the fair alone.", TurnMode.Do),
            Beat(beat(3), Beat.Kind.Narration, "At the fair the fortune-teller's tent is empty."),
        )
        scene(1, setOf(helga.id))
        scene(3)

        val helgas = assemble(story, Speaker.Person(helga.id), present = setOf(helga.id))

        assertEquals(listOf(beat(1)), helgas.scenes.map { it.beat })
        assertFalse(helgas.scenes.any { scene -> scene.parts.any { "tent" in it.text } })
    }

    @Test
    fun `a thought, and what only the player's character perceived, never reach anyone else`() = runTest {
        val told = Telling(
            listOf(
                Told("You set the cup down."),
                Told("The stolen ring burns in your pocket.", Hearers.You),
                Told("Helga squints. \"You look different.\"", speaker = Speaker.Person(helga.id)),
            ),
        )
        val story = story(
            opening,
            Beat(beat(2), Beat.Kind.Turn, "If she finds out I'm done for.", TurnMode.Think),
            Beat(beat(3), Beat.Kind.Narration, told.text, tellings = listOf(told)),
        )
        scene(1, setOf(helga.id))
        scene(3, setOf(helga.id))

        val helgas = assemble(story, Speaker.Person(helga.id), present = setOf(helga.id))
        val heard = helgas.scenes.flatMap { it.parts }.joinToString(" ") { it.text }

        assertFalse("found out" in heard || "done for" in heard)
        assertFalse("ring" in heard)
        assertTrue("You set the cup down." in heard && "You look different" in heard)
    }

    @Test
    fun `what the player wrote they do reaches others only as the beat told it, and what they say as said`() = runTest {
        val told = Telling(
            listOf(
                Told("Pip feeds the fish."),
                Told("Behind his back you slide the mirror under your pillow.", Hearers.You),
            ),
        )
        val story = story(
            opening,
            Beat(beat(2), Beat.Kind.Turn, "I hide the mirror under my pillow.", TurnMode.Do),
            Beat(beat(3), Beat.Kind.Narration, told.text, tellings = listOf(told)),
            Beat(beat(4), Beat.Kind.Turn, "Pip, seen anything strange?", TurnMode.Say),
            Beat(beat(5), Beat.Kind.Turn, "I shove the mirror deeper.", TurnMode.Do),
        )
        scene(1, setOf(pip.id))
        scene(3, setOf(pip.id))

        val pips = assemble(story, Speaker.Person(pip.id), present = setOf(pip.id))
        val perceived = pips.scenes.flatMap { scene -> scene.parts.map { it.text } }

        assertFalse(perceived.any { "mirror" in it }, perceived.toString())
        assertTrue("Pip feeds the fish." in perceived, perceived.toString())
        assertTrue("Pip, seen anything strange?" in perceived, perceived.toString())
    }

    @Test
    fun `a whisper reaches only whom it was whispered to`() = runTest {
        val whisper = Telling(listOf(Told("Pip, hide the ring.", Hearers.Only(setOf(pip.id)))))
        val story =
            story(opening, Beat(beat(2), Beat.Kind.Turn, whisper.text, TurnMode.Say, tellings = listOf(whisper)))
        scene(1, setOf(helga.id, pip.id))

        val present = setOf(helga.id, pip.id)
        val helgas = assemble(story, Speaker.Person(helga.id), present)
        val pips = assemble(story, Speaker.Person(pip.id), present)

        assertFalse(helgas.scenes.any { scene -> scene.parts.any { "ring" in it.text } })
        assertTrue(pips.scenes.any { scene -> scene.parts.any { "ring" in it.text } })
    }

    @Test
    fun `a beat not read yet keeps the last scene's people, and whoever speaks in it`() = runTest {
        val told = Telling(listOf(Told("\"Morning!\" Pip calls over the hedge.", speaker = Speaker.Person(pip.id))))
        val story = story(opening, Beat(beat(2), Beat.Kind.Narration, told.text, tellings = listOf(told)))
        scene(1, setOf(helga.id))

        assertEquals(setOf(helga.id, pip.id), assemble.present(story))
        assertEquals(
            listOf(beat(1), beat(2)),
            assemble(story, Speaker.Person(helga.id), setOf(helga.id)).scenes.map {
                it.beat
            },
        )
    }

    @Test
    fun `their own secret is theirs to use, and nobody else's`() = runTest {
        val story = story(opening)
        scene(1, setOf(helga.id, pip.id))

        val helgas = assemble(story, Speaker.Person(helga.id), setOf(helga.id, pip.id))
        val pips = assemble(story, Speaker.Person(pip.id), setOf(helga.id, pip.id))

        assertEquals(Perspective.Secret("She reads the post", sharedWithYou = false), helgas.secret)
        assertFalse(helgas.knowledge.any { "post" in it.text })
        assertNull(pips.secret)
        assertFalse(pips.knowledge.any { "post" in it.text })
        assertEquals(Secret.None, helgas.self.secret)
    }

    @Test
    fun `they know what they perceived or were told, not what only others know`() = runTest {
        val story = story(opening, Beat(beat(2), Beat.Kind.Narration, "Later."))
        scene(1, setOf(helga.id))
        scene(2, setOf(helga.id))
        establish(Fact(FactId("ring"), "Alex stole a ring", setOf(you.id), since = Moment.At(beat(1))), setOf(you.id))
        establish(
            Fact(FactId("bins"), "Pip knocked over the bins", setOf(pip.id), since = Moment.At(beat(1))),
            setOf(you.id, helga.id),
        )
        establish(
            Fact(FactId("fair"), "The fair opens on Sunday", since = Moment.At(beat(1)), audience = Audience.Public),
        )

        val helgas = assemble(story, Speaker.Person(helga.id), setOf(helga.id))

        assertEquals(listOf("Pip knocked over the bins", "The fair opens on Sunday"), helgas.knowledge.map { it.text })
    }

    @Test
    fun `a belief is theirs alone to hold, and what they pinned goes in however much else they know`() = runTest {
        val story = story(opening)
        scene(1, setOf(helga.id))
        establish(
            Fact(FactId("thief"), "Pip is the thief", setOf(pip.id), untrue = true),
            setOf(helga.id),
        )
        val words = "x".repeat(PerspectiveBudget.Default.knowledge)
        establish(Fact(FactId("long"), "Old news $words", since = Moment.At(beat(1))), setOf(helga.id))
        ledgers.append(id, listOf(LedgerOp.Pin(OpId("pin"), Source.Player, FactId("thief"), helga.id, true)))
        val tight = PerspectiveBudget(scenes = 6_000, knowledge = 10)

        val helgas = assemble(story, Speaker.Person(helga.id), setOf(helga.id), budget = tight)
        val pips = assemble(story, Speaker.Person(pip.id), setOf(helga.id, pip.id))

        assertEquals(listOf("Pip is the thief"), helgas.knowledge.map { it.text })
        assertEquals(1, helgas.knowledgeLeftOut)
        assertTrue(pips.knowledge.none { it.text == "Pip is the thief" })
    }

    @Test
    fun `others are seen by name, role, looks and what is known of them, never by what drives them`() = runTest {
        val story = story(opening)
        scene(1, setOf(helga.id, pip.id))

        val pips = assemble(story, Speaker.Person(pip.id), setOf(helga.id, pip.id))

        assertEquals(listOf(you.id, helga.id), pips.around.map { it.person.id })
        assertTrue(pips.around.first().isYou)
        val seenHelga = pips.around.last().person
        assertEquals("the neighbour", seenHelga.role)
        assertEquals(listOf(Property("Age", "seventy")), seenHelga.properties)
        assertNull(seenHelga.wants)
        assertEquals(Secret.None, seenHelga.secret)
        assertEquals(listOf(Feature("freckles")), pips.around.first().person.features)
    }

    @Test
    fun `someone the beat only named knows what everyone knows, and saw nothing`() = runTest {
        val story = story(opening)
        scene(1, setOf(helga.id))
        establish(Fact(FactId("ring"), "Alex stole a ring", setOf(you.id), since = Moment.At(beat(1))), setOf(you.id))
        establish(Fact(FactId("fair"), "The fair opens", since = Moment.At(beat(1)), audience = Audience.Public))

        val innkeeper = assemble(story, Speaker.Unnamed("the innkeeper"), setOf(helga.id))

        assertEquals("the innkeeper", innkeeper.self.name)
        assertEquals(listOf("The fair opens"), innkeeper.knowledge.map { it.text })
        assertTrue(innkeeper.scenes.isEmpty())
        assertNull(innkeeper.secret)
    }

    @Test
    fun `the world they live in comes without the player's plot essentials, and lore only once they met it`() =
        runTest {
            val story = story(opening, Beat(beat(2), Beat.Kind.Narration, "The summer fair is loud."))
            scene(1, setOf(helga.id))
            scene(2)

            val helgas = assemble(story, Speaker.Person(helga.id), setOf(helga.id))

            assertEquals("Keep it warm.", helgas.world.instructions)
            assertTrue(helgas.lore.isEmpty())
            ledgers.reread(
                id,
                beat(2),
                listOf(LedgerOp.Scene(OpId("again"), Source.Scraper(beat(2)), beat(2), null, setOf(helga.id))),
            )
            assertEquals(
                listOf(LoreId("fair")),
                assemble(story, Speaker.Person(helga.id), setOf(helga.id)).lore.map {
                    it.id
                },
            )
        }
}
