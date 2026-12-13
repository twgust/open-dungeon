package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.flatMap
import dev.opendungeon.core.model.map
import dev.opendungeon.core.model.mapError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/** The player asking for a story's chronicle to be summarized again from the start. */
public fun interface ResummarizeChronicle {
    /**
     * Takes every line a model wrote out of [story]'s chronicle and reads the story again, start to latest settled
     * exchange, folding as it goes so it ends as short as a chronicle kept all along. Lines the player wrote or
     * rewrote stay. What was read before a failure stays read.
     */
    public suspend operator fun invoke(story: StoryId): Outcome<Unit, ChronicleError>
}

/**
 * One step at a time, each decided on the chronicle as it then stands: once the model's lines are out, the oldest
 * run past [FoldRules.Keeping] folds, else the oldest unread exchanges are read in parts, a line for every three.
 * Folding before reading on keeps a long story from ever piling up its lines unfolded.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultResummarizeChronicle(
    private val stories: StoryRepository,
    private val models: ResolveSummaryModel,
    private val chronicler: Chronicler,
    private val ids: IdGenerator,
) : ResummarizeChronicle {

    override suspend fun invoke(story: StoryId): Outcome<Unit, ChronicleError> {
        val model = models(story).first()?.model
            ?: return Outcome.Failure(ChronicleError.Drafting(DraftingError.NoModel))
        val cleared = clear(story)
        if (cleared is Outcome.Failure) return cleared
        repeat(MOST_STEPS) {
            when (val stepped = step(story, model)) {
                is Outcome.Failure -> return Outcome.Failure(stepped.error)
                is Outcome.Success -> if (!stepped.value) return Outcome.Success(Unit)
            }
        }
        return Outcome.Success(Unit)
    }

    /** Takes the model's lines out, deciding again on a chronicle that changed meanwhile. */
    private suspend fun clear(story: StoryId): Outcome<Unit, ChronicleError> {
        repeat(MOST_STEPS) {
            val cleared = stories.story(story).mapError(ChronicleError::Storage).flatMap { stored ->
                val written = stored?.chronicle?.passages.orEmpty().filterNot(Passage::kept)
                if (written.isEmpty()) {
                    Outcome.Success(true)
                } else {
                    stories.editChronicle(story, remove = written.map(Passage::id), expected = written)
                        .mapError(ChronicleError::Storage)
                }
            }
            if (cleared !is Outcome.Success || cleared.value) return cleared.map { }
        }
        return Outcome.Success(Unit)
    }

    /** Folds or reads once: `false` once nothing is left to do. */
    private suspend fun step(story: StoryId, model: AiModel): Outcome<Boolean, ChronicleError> =
        stories.story(story).mapError(ChronicleError::Storage).flatMap { stored ->
            val current = stored?.let { it.chronicle.current(it.beats) }.orEmpty()
            val fold = Folds.next(current, FoldRules.Keeping)
            val part = stored?.let { Reads.oldestUnread(it.beats, current) }
            when {
                stored == null -> Outcome.Success(false)
                // A step the chronicle changed under is decided again, so it counts as one made.
                fold != null -> Folds.fold(stored, fold, model, stories, chronicler, ids).map { true }
                part != null -> Reads.read(
                    stored,
                    part,
                    Reads.linesFor(part.exchanges),
                    marked = false,
                    model,
                    stories,
                    chronicler,
                    ids,
                ).map { true }
                else -> Outcome.Success(false)
            }
        }

    internal companion object {
        /** The most steps one ask takes, so a chronicle that keeps changing underneath never holds it for ever. */
        const val MOST_STEPS: Int = 200
    }
}
