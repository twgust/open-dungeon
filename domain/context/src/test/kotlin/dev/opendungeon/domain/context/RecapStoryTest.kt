package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.CreationFacts
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class RecapStoryTest {

    private val you = Character(CharacterId("alex"), name = "Alex", properties = listOf(Property("Body", "a boy")))
    private val helga = Character(CharacterId("helga"), name = "Helga Berg")
    private val pip = Character(CharacterId("pip"), name = "Pip")
    private val b1 = BeatId("b1")
    private val b3 = BeatId("b3")
    private val linden = Story(
        id = StoryId("linden"),
        setup = StorySetup(protagonist = you, cast = listOf(helga, pip)),
        beats = listOf(
            Beat(b1, Beat.Kind.Opening, "Dawn on Linden Street."),
            Beat(BeatId("b2"), Beat.Kind.Turn, "I knock on Helga's door."),
            Beat(b3, Beat.Kind.Narration, "Helga opens, Pip behind her."),
        ),
    )
    private val ledgers = InMemoryLedgers()

    /** The stories list says [linden] was played at the epoch, so the clock alone sets how long ago that was. */
    private fun recap(away: Duration) = DefaultRecapStory(
        InMemoryStories(linden),
        ledgers,
        DefaultAssembleNarration(ledgers),
        object : Clock {
            override fun now(): Instant = Instant.fromEpochMilliseconds(0) + away
        },
    )

    private suspend fun readTheStory() {
        val scraped = Source.Scraper(b3)
        val known = { fact: Fact ->
            listOf(
                LedgerOp.Establish(OpId("e-${fact.id.value}"), scraped, fact),
                LedgerOp.Perceive(
                    OpId("p-${fact.id.value}"),
                    scraped,
                    Perception(PerceptionId("p-${fact.id.value}"), fact.id, you.id, Moment.At(b3), How.Witnessed),
                ),
            )
        }
        val girl = Fact(
            FactId("girl"),
            "a girl",
            setOf(you.id),
            property = "Body",
            since = Moment.At(b3),
            replaces = CreationFacts.propertyId(you.id, "Body"),
        )
        ledgers.append(
            linden.id,
            listOf(
                LedgerOp.Scene(OpId("s1"), Source.Scraper(b1), b1, StoryTime("Sunday dawn"), emptySet()),
                LedgerOp.Scene(OpId("s3"), scraped, b3, StoryTime("Sunday morning"), setOf(helga.id, pip.id)),
            ) + known(Fact(FactId("dog"), "Helga's dog is missing", setOf(helga.id), since = Moment.At(b3))) +
                known(girl),
        )
    }

    @Test
    fun `after a break, the recap says when and with whom the story stood, and what it lately established`() = runTest {
        readTheStory()

        assertEquals(
            Recap(
                awayFor = 20.hours,
                time = "Sunday morning",
                present = listOf("Helga Berg", "Pip"),
                // A property such as a body now a girl's is on the cards, so the recap leaves it out.
                lately = listOf("Helga's dog is missing"),
            ),
            recap(20.hours)(linden),
        )
    }

    @Test
    fun `a story played lately gets no recap`() = runTest {
        readTheStory()
        assertNull(recap(1.hours)(linden))
    }

    @Test
    fun `a story its ledger says nothing of gets no recap`() = runTest {
        assertNull(recap(20.hours)(linden))
    }
}
