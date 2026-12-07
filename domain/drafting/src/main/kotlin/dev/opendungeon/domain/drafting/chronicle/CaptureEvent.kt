package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.flatMap
import dev.opendungeon.core.model.mapError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/** The player marking that something significant just happened, for the chronicle to keep. */
public fun interface CaptureEvent {
    /**
     * Reads the latest beats of [story] that no line tells yet, the open exchange among them, and keeps the turning
     * point they hold as a line after the rest: `true` when a line was kept, `false` when there was nothing new to read
     * or nothing in it turned the story.
     */
    public suspend operator fun invoke(story: StoryId): Outcome<Boolean, ChronicleError>
}

/**
 * Looks back from the latest beat over a few exchanges, to the last beat a line tells, so the model sees what led to
 * the moment as well as the moment itself, and asks for one line.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultCaptureEvent(
    private val stories: StoryRepository,
    private val models: ResolveSummaryModel,
    private val chronicler: Chronicler,
    private val ids: IdGenerator,
) : CaptureEvent {

    override suspend fun invoke(story: StoryId): Outcome<Boolean, ChronicleError> =
        stories.story(story).mapError(ChronicleError::Storage).flatMap { stored ->
            val part = stored?.let { Reads.latestUntold(it.beats, it.chronicle.current(it.beats)) }
            val model = part?.let { models(story).first()?.model }
            when {
                stored == null || part == null -> Outcome.Success(false)
                model == null -> Outcome.Failure(ChronicleError.Drafting(DraftingError.NoModel))
                else -> Reads.read(stored, part, most = 1, marked = true, model, stories, chronicler, ids)
            }
        }
}
