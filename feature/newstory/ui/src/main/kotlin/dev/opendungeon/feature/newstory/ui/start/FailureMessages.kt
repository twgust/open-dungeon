package dev.opendungeon.feature.newstory.ui.start

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.ui.ErrorMessages
import dev.opendungeon.core.ui.errorMessages
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.feature.newstory.domain.StartFailure
import dev.opendungeon.feature.newstory.ui.R

/** The words for each failure, read while composing. */
internal class FailureMessages(
    private val storageFull: String,
    private val storage: String,
    private val noModel: String,
    private val unusable: String,
    private val noProvider: String,
    private val refused: String,
    private val interrupted: String,
    private val schemaMismatch: String,
    private val access: ErrorMessages,
) {
    fun of(failure: StartFailure): String = when (failure) {
        is StartFailure.Storage -> of(failure.error)
        is StartFailure.Drafting -> of(failure.error)
    }

    fun of(error: StorageError): String = when (error) {
        StorageError.Full -> storageFull
        is StorageError.Failed -> storage
    }

    private fun of(error: DraftingError): String = when (error) {
        DraftingError.NoModel -> noModel
        DraftingError.Unusable -> unusable
        is DraftingError.Generation -> when (val cause = error.error) {
            is GenerationError.Access -> access.of(cause.error)
            GenerationError.NoProvider -> noProvider
            GenerationError.Refused -> refused
            GenerationError.Interrupted -> interrupted
            is GenerationError.SchemaMismatch -> schemaMismatch
        }
    }
}

@Composable
internal fun failureMessages() = FailureMessages(
    storageFull = stringResource(R.string.failure_storage_full),
    storage = stringResource(R.string.failure_storage),
    noModel = stringResource(R.string.failure_no_model),
    unusable = stringResource(R.string.failure_unusable),
    noProvider = stringResource(R.string.failure_no_provider),
    refused = stringResource(R.string.failure_refused),
    interrupted = stringResource(R.string.failure_interrupted),
    schemaMismatch = stringResource(R.string.failure_schema_mismatch),
    access = errorMessages(),
)
