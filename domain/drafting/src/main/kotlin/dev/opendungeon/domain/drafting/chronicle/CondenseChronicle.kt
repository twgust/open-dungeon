package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.flatMap
import dev.opendungeon.core.model.map
import dev.opendungeon.core.model.mapError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/** The player asking for a story's chronicle shorter, now. */
public fun interface CondenseChronicle {
    /**
     * Folds [story]'s chronicle down to a few recent events under a few arcs, as far as it goes. Lines the player
     * wrote stay as they are. What was folded before a failure stays folded.
     */
    public suspend operator fun invoke(story: StoryId): Outcome<Unit, ChronicleError>
}

/**
 * Folds one run at a time under [FoldRules.Condensing], each decided on the chronicle as it then stands, so a fold the
 * keeper made meanwhile is built on rather than undone.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultCondenseChronicle(
    private val stories: StoryRepository,
    private val models: ResolveSummaryModel,
    private val chronicler: Chronicler,
    private val ids: IdGenerator,
) : CondenseChronicle {

    override suspend fun invoke(story: StoryId): Outcome<Unit, ChronicleError> {
        repeat(MOST_FOLDS) {
            when (val folded = foldNext(story)) {
                is Outcome.Failure -> return Outcome.Failure(folded.error)
                is Outcome.Success -> if (!folded.value) return Outcome.Success(Unit)
            }
        }
        return Outcome.Success(Unit)
    }

    /** Folds the next run of [story]'s chronicle: `false` once nothing is left to fold. */
    private suspend fun foldNext(story: StoryId): Outcome<Boolean, ChronicleError> =
        stories.story(story).mapError(ChronicleError::Storage).flatMap { stored ->
            val run = stored?.let { Folds.next(it.chronicle.current(it.beats), FoldRules.Condensing) }
            val model = run?.let { models(story).first()?.model }
            when {
                stored == null || run == null -> Outcome.Success(false)
                model == null -> Outcome.Failure(ChronicleError.Drafting(DraftingError.NoModel))
                // A fold the chronicle changed under is decided again, so it counts as one made.
                else -> Folds.fold(stored, run, model, stories, chronicler, ids).map { true }
            }
        }

    internal companion object {
        /** The most folds one ask makes, so a chronicle that keeps changing underneath never holds it for ever. */
        const val MOST_FOLDS: Int = 24
    }
}
