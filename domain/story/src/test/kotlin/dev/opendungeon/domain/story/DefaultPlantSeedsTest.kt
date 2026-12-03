package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class DefaultPlantSeedsTest {

    private val writtenAt = Instant.parse("2026-01-01T00:00:00Z")

    private fun seed(id: String) = StorySeed(
        Story(
            id = StoryId(id),
            setup = StorySetup(),
            beats = listOf(Beat(BeatId("$id-opening"), Beat.Kind.Opening, "It begins.")),
            title = id,
        ),
        writtenAt,
    )

    private val salt = seed("salt")
    private val brine = seed("brine")

    private class Ledger(var fail: Boolean = false) : SeedLedger {
        val marked = mutableSetOf<StoryId>()

        override suspend fun planted(): Outcome<Set<StoryId>, StorageError> =
            if (fail) Outcome.Failure(StorageError.Full) else Outcome.Success(marked.toSet())

        override suspend fun markPlanted(id: StoryId): Outcome<Unit, StorageError> {
            marked += id
            return Outcome.Success(Unit)
        }
    }

    private fun plant(stories: StoryRepository, ledger: SeedLedger, vararg seeds: StorySeed) = DefaultPlantSeeds(
        object : StorySeeds {
            override val all = seeds.toList()
        },
        stories,
        ledger,
    )

    @Test
    fun `every seed is planted as written, as last played when it was written`() = runTest {
        val stories = InMemoryStories()
        val ledger = Ledger()

        assertEquals(Outcome.Success(Unit), plant(stories, ledger, salt, brine)())

        assertEquals(salt.story, stories.stored(salt.story.id))
        assertEquals(brine.story, stories.stored(brine.story.id))
        assertEquals(setOf(writtenAt), stories.stories.first().map { it.playedAt }.toSet())
        assertEquals(setOf(salt.story.id, brine.story.id), ledger.marked)
    }

    @Test
    fun `a seed planted once stays deleted`() = runTest {
        val stories = InMemoryStories()
        val ledger = Ledger()
        plant(stories, ledger, salt)()
        stories.trash(salt.story.id)
        stories.emptyTrash()

        plant(stories, ledger, salt)()

        assertNull(stories.stored(salt.story.id))
    }

    @Test
    fun `a copy already on the phone is kept, and the seed counts as planted`() = runTest {
        val played = salt.story.copy(beats = salt.story.beats + Beat(BeatId("turn"), Beat.Kind.Turn, "You wave."))
        val stories = InMemoryStories(played)
        val ledger = Ledger()

        plant(stories, ledger, salt)()

        assertEquals(played, stories.stored(salt.story.id))
        assertEquals(setOf(salt.story.id), ledger.marked)
    }

    @Test
    fun `nothing is planted while the ledger cannot be read`() = runTest {
        val stories = InMemoryStories()

        assertEquals(Outcome.Failure(StorageError.Full), plant(stories, Ledger(fail = true), salt)())
        assertNull(stories.stored(salt.story.id))
    }

    @Test
    fun `a seed that could not be stored is not marked, so the next library plants it`() = runTest {
        val stories = InMemoryStories().apply { fail = 1 }
        val ledger = Ledger()

        assertEquals(Outcome.Failure(StorageError.Full), plant(stories, ledger, salt, brine)())
        assertEquals(emptySet(), ledger.marked)

        plant(stories, ledger, salt, brine)()
        assertEquals(setOf(salt.story.id, brine.story.id), ledger.marked)
    }
}
