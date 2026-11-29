package dev.opendungeon.domain.openrouter

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import kotlinx.coroutines.flow.Flow

/**
 * Which model the player writes with, and how they tuned each model they have tried. Tunings are kept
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
     * The model that reads each beat into a story's ledger, or `null` when it is the model each story writes with.
     * Reading is bookkeeping, so a cheaper model often does it as well.
     */
    public val readerModel: Flow<ModelId?>

    /** Makes [id] the model that reads, or, for `null`, lets each story's writing model read it again. */
    public suspend fun chooseReader(id: ModelId?): Outcome<Unit, DataError>

    /** [id]'s tuning, [Tuning.Untouched] when it was never tuned. Emits on every change. */
    public fun tuning(id: ModelId): Flow<Tuning>

    public suspend fun saveTuning(id: ModelId, tuning: Tuning): Outcome<Unit, DataError>
}
