package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlin.time.Instant

/**
 * A story the app ships ready to play: set up in full and begun at its opening. Its ids never change, so every phone
 * plants the same story, and a copy played on one phone is the same story to sync on another.
 */
public data class StorySeed(
    val story: Story,
    /**
     * When it was written, which it counts as last played at until the player plays it: older than any play, so a
     * copy played anywhere is always the newer one.
     */
    val writtenAt: Instant,
) {
    init {
        require(story.title != null) { "A seed is listed by its title, so it has one" }
    }
}

/** The stories the app ships. */
public interface StorySeeds {
    public val all: List<StorySeed>
}

@Inject
@ContributesBinding(AppScope::class)
public class BundledStorySeeds : StorySeeds {
    override val all: List<StorySeed> = listOf(SkippaBunny.SEED)
}

/**
 * Which seeds were planted on this phone, so each is planted once: a seed the player deletes stays deleted.
 *
 * Storage failures are expected, if rare, and come back as [StorageError]; nothing here throws them.
 */
public interface SeedLedger {
    public suspend fun planted(): Outcome<Set<StoryId>, StorageError>

    public suspend fun markPlanted(id: StoryId): Outcome<Unit, StorageError>
}

/**
 * Puts every seed not yet planted on this phone among the stories. A story with a seed's id that is already stored,
 * brought by sync or a backup, is never written over: the seed only counts as planted.
 */
public interface PlantSeeds {
    public suspend operator fun invoke(): Outcome<Unit, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultPlantSeeds(
    private val seeds: StorySeeds,
    private val stories: StoryRepository,
    private val ledger: SeedLedger,
) : PlantSeeds {

    override suspend fun invoke(): Outcome<Unit, StorageError> {
        val planted = when (val read = ledger.planted()) {
            is Outcome.Failure -> return read
            is Outcome.Success -> read.value
        }
        for (seed in seeds.all) {
            if (seed.story.id in planted) continue
            val brought = stories.bring(seed.story, seed.writtenAt)
            if (brought is Outcome.Failure) return brought
            val marked = ledger.markPlanted(seed.story.id)
            if (marked is Outcome.Failure) return marked
        }
        return Outcome.Success(Unit)
    }
}
