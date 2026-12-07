package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.openrouter.ModelSetupRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/**
 * Keeps [Tuning] for a model. A tuning belongs to the model, not to a story, so every story the model writes follows
 * it, and [ResolveStoryModels.writer] emits it again once kept.
 */
public fun interface TuneModel {
    public suspend operator fun invoke(model: ModelId, tuning: Tuning): Outcome<Unit, DataError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultTuneModel(private val setup: ModelSetupRepository) : TuneModel {
    override suspend fun invoke(model: ModelId, tuning: Tuning): Outcome<Unit, DataError> =
        setup.saveTuning(model, tuning)
}
