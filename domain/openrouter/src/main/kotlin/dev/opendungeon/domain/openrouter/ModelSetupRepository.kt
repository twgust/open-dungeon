package dev.opendungeon.domain.openrouter

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import kotlinx.coroutines.flow.Flow

/**
 * Which model the player writes with, which keeps the summaries of stories, and how they tuned each model they have tried. Tunings are kept
 * per model, so switching away and back finds a model as it was left.
 *
 * A database that cannot be read offers no choice and no tuning, rather than fail whoever follows it; writes say
 * their failure as [DataError.Storage].
 */
public interface ModelSetupRepository {

    /** The chosen model's id, or `null` before the first choice. It may name a model no longer offered. */
    public val chosenModel: Flow<ModelId?>

    public suspend fun choose(id: ModelId): Outcome<Unit, DataError>

    /**
     * The id of the model that keeps every story's summary, or `null` while each story's own model keeps it. It may
     * name a model no longer offered.
     */
    public val summaryModel: Flow<ModelId?>

    /** Keeps every story's summary with [id] from now on, or, for `null`, with each story's own model. */
    public suspend fun chooseSummary(id: ModelId?): Outcome<Unit, DataError>

    /** [id]'s tuning, [Tuning.Untouched] when it was never tuned. Emits on every change. */
    public fun tuning(id: ModelId): Flow<Tuning>

    public suspend fun saveTuning(id: ModelId, tuning: Tuning): Outcome<Unit, DataError>
}
