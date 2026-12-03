package dev.opendungeon.feature.cast.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

/** The story keeps cards for the mill, Grandpa's key and the Crow Court, in that order. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemovalsTest {

    private val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill")
    private val key = LoreCard(LoreId("key"), LoreKind.Thing, "Grandpa's key")
    private val crow = LoreCard(LoreId("crow"), LoreKind.Group, "The Crow Court")

    private val story =
        Story(
            id = StoryId("linden"),
            setup = StorySetup(lore = listOf(mill, key, crow)),
            beats = listOf(Beat(BeatId("dawn"), Beat.Kind.Opening, "Dawn.")),
        )

    private val stories = InMemoryStories(story)

    private fun TestScope.removals() = DefaultRemovals(backgroundScope, stories, undoWindow = 6.seconds)

    private fun cards(): List<LoreId>? = stories.stored(story.id)?.setup?.lore?.map { it.id }

    @Test
    fun `a card taken off comes back in its place on undo`() = runTest {
        val removals = removals()

        removals.takeOff(story.id, key.id)
        runCurrent()
        assertEquals(listOf(mill.id, crow.id), cards())
        assertEquals(Removed.Card("Grandpa's key"), removals.offered.value)

        removals.undo()
        runCurrent()
        assertEquals(listOf(mill.id, key.id, crow.id), cards())
        assertNull(removals.offered.value)
    }

    @Test
    fun `the offer lasts the undo window, and a later removal takes its place`() = runTest {
        val removals = removals()

        removals.takeOff(story.id, mill.id)
        runCurrent()
        advanceTimeBy(4.seconds)
        removals.takeOff(story.id, crow.id)
        runCurrent()
        assertEquals(Removed.Card("The Crow Court"), removals.offered.value)

        advanceTimeBy(4.seconds)
        runCurrent()
        assertEquals(Removed.Card("The Crow Court"), removals.offered.value, "the later removal has its own window")
        advanceTimeBy(3.seconds)
        runCurrent()
        assertNull(removals.offered.value)

        removals.undo()
        runCurrent()
        assertEquals(listOf(key.id), cards(), "nothing is undone once the offer is over")
    }

    @Test
    fun `what is already gone is not removed, and nothing is offered`() = runTest {
        val removals = removals()

        removals.takeOff(story.id, LoreId("gone"))
        removals.takeOff(StoryId("gone"), mill.id)
        runCurrent()

        assertNull(removals.offered.value)
        assertEquals(listOf(mill.id, key.id, crow.id), cards())
    }

    @Test
    fun `a removal or an undo that cannot be kept says so, and offers nothing back`() = runTest {
        val removals = removals()
        removals.failures.test {
            stories.fail = 1
            removals.takeOff(story.id, key.id)
            runCurrent()
            assertEquals(RemovalFailure.Remove(StorageError.Full), awaitItem())
            assertNull(removals.offered.value)
            assertEquals(listOf(mill.id, key.id, crow.id), cards())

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
