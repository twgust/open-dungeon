package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.drafting.TuneModel
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/**
 * Tunes the model that writes a story: [Sampler] let go at a value, for every story that model writes, since a tuning
 * belongs to the model. Let go beside where it sits unset, it is unset again and the provider chooses. A sampler the
 * model does not take, or a value it already has, changes nothing.
 *
 * The session follows the writer, so a kept tuning shows through [PlayState.model] from there.
 */
public fun interface TuneStory {
    /** `null` once kept, or when there was nothing to keep; else why it could not be. */
    public suspend operator fun invoke(story: StoryId, sampler: Sampler, value: Double): PlayFailure?
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultTuneStory(private val models: ResolveStoryModels, private val tuneModel: TuneModel) : TuneStory {
    override suspend fun invoke(story: StoryId, sampler: Sampler, value: Double): PlayFailure? {
        val writer = models.writer(story).first()?.drafting ?: return null
        return tuneModel.tune(writer, sampler, value)
    }
}
