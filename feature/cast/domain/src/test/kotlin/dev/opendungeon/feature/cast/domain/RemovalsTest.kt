package dev.opendungeon.feature.cast.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.CreationFacts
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
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Alex wakes up a girl at dawn, and at noon Saga hears of the plan to say Alex moved away. The story keeps cards
 * for the mill, Grandpa's key and the Crow Court, in that order.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemovalsTest {

    private val alex = Character(CharacterId("alex"), name = "Alex", properties = listOf(Property("Body", "a boy")))
    private val saga = Character(CharacterId("saga"), name = "Saga")
    private val dawn = BeatId("dawn")
    private val noon = BeatId("noon")
    private val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill")
    private val key = LoreCard(LoreId("key"), LoreKind.Thing, "Grandpa's key")
    private val crow = LoreCard(LoreId("crow"), LoreKind.Group, "The Crow Court")

    private val story = Story(
        id = StoryId("linden"),
        setup = StorySetup(protagonist = alex, cast = listOf(saga), lore = listOf(mill, key, crow)),
        beats = listOf(Beat(dawn, Beat.Kind.Opening, "You wake up a girl."), Beat(noon, Beat.Kind.Narration, "Saga.")),
    )

    private val girl = Fact(
        FactId("girl"),
        "a girl",
        setOf(alex.id),
        "Body",
        Moment.At(dawn),
        replaces = CreationFacts.propertyId(alex.id, "Body"),
        audience = Audience.Visible,
    )
    private val plan = Fact(FactId("plan"), "Saga will tell the school you moved away", since = Moment.At(noon))

    private val log = listOf(
        LedgerOp.Scene(OpId("s-dawn"), Source.Scraper(dawn), dawn, StoryTime("Sunday, dawn"), emptySet()),
        LedgerOp.Scene(OpId("s-noon"), Source.Scraper(noon), noon, StoryTime("Sunday noon"), setOf(saga.id)),
        LedgerOp.Establish(OpId("o-girl"), Source.Scraper(dawn), girl),
        LedgerOp.Establish(OpId("o-plan"), Source.Scraper(noon), plan),
        LedgerOp.Perceive(
            OpId("p-plan-saga"),
            Source.Scraper(noon),
            Perception(PerceptionId("p-plan-saga"), plan.id, saga.id, Moment.At(noon), How.Witnessed),
        ),
    )

    private val stories = InMemoryStories(story)
    private val logs = InMemoryLedgers(mapOf(story.id to log))
    private val ledgers = DefaultStoryLedgers(stories, logs)
    private val book = DefaultCastBook(ledgers, logs, stories, Counting())

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "new-${++next}"
    }

    private fun TestScope.removals() =
        DefaultRemovals(backgroundScope, ledgers, logs, stories, Counting(), undoWindow = 6.seconds)

    private suspend fun body(): String? =
        checkNotNull(book.person(story.id, alex.id, at = null, authorView = false).first()).now
            .single { it.label == "Body" }.value

    private suspend fun sagaKnowsPlan(): Boolean =
        checkNotNull(book.person(story.id, saga.id, at = null, authorView = false).first()).knows.all
            .any { it.fact == plan.id }

    private suspend fun cards(): List<LoreId> = checkNotNull(stories.story(story.id).value()).setup.lore.map { it.id }

    private fun <T> Outcome<T, StorageError>.value(): T = (this as Outcome.Success).value

    @Test
    fun `a fact never so leaves the story, what it replaced holds again, and undo brings it back`() = runTest {
        val removals = removals()

        removals.neverSo(story.id, girl.id)
        runCurrent()
        assertEquals("a boy", body())
        assertEquals(Removed.Fact, removals.offered.value)

        removals.undo()
        runCurrent()
        assertEquals("a girl", body())
        assertNull(removals.offered.value)
        assertTrue(logs.stored(story.id).containsAll(log), "nothing is ever taken out of the log")
    }

    @Test
    fun `someone who never knew forgets it alone, named, and undo gives it back`() = runTest {
        val removals = removals()

        removals.neverKnew(story.id, plan.id, PerceptionId("p-plan-saga"))
        runCurrent()
        assertFalse(sagaKnowsPlan())
        assertEquals(Removed.Knowing("Saga"), removals.offered.value)
        assertNotNull(DefaultStoryLedgers.fold(story, logs.stored(story.id)).entry(plan.id), "the fact stays")

        removals.undo()
        runCurrent()
        assertTrue(sagaKnowsPlan())
    }

    @Test
    fun `a card taken off comes back in its place on undo, and the ledger is left as it was`() = runTest {
        val removals = removals()

        removals.takeOff(story.id, key.id)
        runCurrent()
        assertEquals(listOf(mill.id, crow.id), cards())
        assertEquals(Removed.Card("Grandpa's key"), removals.offered.value)
        assertEquals(log, logs.stored(story.id))

        removals.undo()
        runCurrent()
        assertEquals(listOf(mill.id, key.id, crow.id), cards())
    }

    @Test
    fun `the offer lasts the undo window, and a later removal takes its place`() = runTest {
        val removals = removals()

        removals.takeOff(story.id, mill.id)
        runCurrent()
        advanceTimeBy(4.seconds)
        removals.neverSo(story.id, girl.id)
        runCurrent()
        assertEquals(Removed.Fact, removals.offered.value)

        advanceTimeBy(4.seconds)
        runCurrent()
        assertEquals(Removed.Fact, removals.offered.value, "the later removal has its own window")
        advanceTimeBy(3.seconds)
        runCurrent()
        assertNull(removals.offered.value)

        removals.undo()
        runCurrent()
        assertEquals("a boy", body(), "nothing is undone once the offer is over")
        assertEquals(listOf(key.id, crow.id), cards(), "only the latest removal was ever offered")
    }

    @Test
    fun `what is already gone is not removed, and nothing is offered`() = runTest {
        val removals = removals()

        removals.neverSo(story.id, FactId("gone"))
        removals.neverKnew(story.id, plan.id, PerceptionId("gone"))
        removals.takeOff(story.id, LoreId("gone"))
        removals.neverSo(StoryId("gone"), girl.id)
        runCurrent()

        assertNull(removals.offered.value)
        assertEquals(log, logs.stored(story.id))
        assertEquals(emptyList(), logs.writes)
    }

    @Test
    fun `a removal or an undo that cannot be kept says so, and offers nothing back`() = runTest {
        val removals = removals()
        removals.failures.test {
            logs.fail = 1
            removals.neverSo(story.id, girl.id)
            runCurrent()
            assertEquals(RemovalFailure.Remove(StorageError.Full), awaitItem())
            assertNull(removals.offered.value)
            assertEquals("a girl", body())

            removals.takeOff(story.id, mill.id)
            runCurrent()
            stories.fail = 1
            removals.undo()
            runCurrent()
            assertEquals(RemovalFailure.Undo(StorageError.Full), awaitItem())
            assertEquals(listOf(key.id, crow.id), cards())
        }
    }
}
