package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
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
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The mill on Linden Street, which the story burns down at noon, and what the player knows of it. */
class LoreBookTest {

    private val alex = Character(CharacterId("alex"), name = "Alex")
    private val saga = Character(CharacterId("saga"), name = "Saga")
    private val dawn = BeatId("dawn")
    private val noon = BeatId("noon")
    private val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill", "Where the river bends")

    private val story = Story(
        id = StoryId("linden"),
        setup = StorySetup(protagonist = alex, cast = listOf(saga), lore = listOf(mill)),
        beats = listOf(Beat(dawn, Beat.Kind.Opening, "Dawn."), Beat(noon, Beat.Kind.Narration, "Smoke.")),
    )

    private val standing = Fact(FactId("standing"), "The mill stands empty", concerns = setOf(mill.id))
    private val burned = Fact(
        FactId("burned"),
        "The mill burned down",
        since = Moment.At(noon),
        replaces = standing.id,
        concerns = setOf(mill.id),
    )
    private val hidden = Fact(FactId("hidden"), "Saga set the fire", since = Moment.At(noon), concerns = setOf(mill.id))

    private val log = listOf(
        LedgerOp.Scene(OpId("s-dawn"), Source.Scraper(dawn), dawn, StoryTime("Sunday dawn"), emptySet()),
        LedgerOp.Scene(OpId("s-noon"), Source.Scraper(noon), noon, StoryTime("Sunday noon"), setOf(saga.id)),
        LedgerOp.Establish(OpId("o-standing"), Source.Player, standing),
        LedgerOp.Establish(OpId("o-burned"), Source.Scraper(noon), burned),
        LedgerOp.Establish(OpId("o-hidden"), Source.Scraper(noon), hidden),
        knows("p-standing", standing.id, Moment.Start, How.FromTheStart),
        knows("p-burned", burned.id, Moment.At(noon), How.Witnessed),
    )

    private fun knows(id: String, fact: FactId, at: Moment, how: How) =
        LedgerOp.Perceive(OpId(id), Source.Player, Perception(PerceptionId(id), fact, alex.id, at, how))

    private val stories = InMemoryStories(story)
    private val logs = InMemoryLedgers(mapOf(story.id to log))
    private val book = DefaultCastBook(DefaultStoryLedgers(stories, logs), logs, stories, Counting())
    private val cards = DefaultLoreBook(DefaultStoryLedgers(stories, logs), logs, stories, Counting())

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "new-${++next}"
    }

    private suspend fun lore(): List<LoreRow> = checkNotNull(book.people(story.id).first()).lore

    @Test
    fun `a card lists what the player knows of it, oldest first, the past marked as past`() = runTest {
        val row = lore().single()

        assertEquals(mill, row.card)
        assertEquals(listOf("The mill stands empty", "The mill burned down"), row.facts.map { it.text })
        assertEquals(TimeMark(2, "Sunday noon"), row.facts.first().until)
        assertEquals(Author.Player, row.facts.first().by)
        assertEquals(Author.Story, row.facts.last().by)
        assertTrue(row.facts.none { it.text == "Saga set the fire" }, "what the player has not learned stays out")
    }

    @Test
    fun `a new card is added after the others, and writing one again keeps its place and its facts`() = runTest {
        val added = cards.putLore(story.id, null, LoreKind.Thing, "  Grandpa's key ", " ")
        assertEquals(Outcome.Success(LoreId("new-1")), added)

        cards.putLore(story.id, mill.id, LoreKind.Place, "The Burned Mill", "Ash by the river")

        val rows = lore()
        assertEquals(listOf("The Burned Mill", "Grandpa's key"), rows.map { it.card.name })
        assertEquals(null, rows.last().card.description, "a blank description is none")
        assertEquals(2, rows.first().facts.size)
    }

    @Test
    fun `a blank name or a card that is gone writes nothing`() = runTest {
        assertEquals(Outcome.Success(null), cards.putLore(story.id, null, LoreKind.Place, " ", "Somewhere"))
        assertEquals(Outcome.Success(null), cards.putLore(story.id, LoreId("gone"), LoreKind.Place, "Mill", ""))
        assertEquals(listOf(mill), lore().map { it.card })
    }

    @Test
    fun `a card taken off leaves the ledger as it was`() = runTest {
        cards.removeLore(story.id, mill.id)

        assertEquals(emptyList(), lore())
        val ledger = DefaultStoryLedgers.fold(story, logs.log(story.id).first())
        assertTrue(ledger.entries.any { it.id == burned.id })
    }

    @Test
    fun `a note on a card is known to you, from the start or from the latest beat`() = runTest {
        cards.noteLore(story.id, mill.id, " The miller's ghost walks there ", Verb.FixTheRecord)
        cards.noteLore(story.id, mill.id, "The ruin is fenced off", Verb.FromNowOn)
        cards.noteLore(story.id, mill.id, " ", Verb.FromNowOn)

        val facts = lore().single().facts
        assertEquals(
            listOf(
                "The mill stands empty",
                "The miller's ghost walks there",
                "The mill burned down",
                "The ruin is fenced off",
            ),
            facts.map { it.text },
        )
        assertEquals(TimeMark(0, null), facts[1].since)
        assertEquals(TimeMark(2, "Sunday noon"), facts.last().since)
    }
}
