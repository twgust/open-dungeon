package dev.opendungeon.data.cover

import android.content.Context
import android.content.SharedPreferences
import dev.opendungeon.core.credentials.ApiKeyStore
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.network.OpenRouterApi
import dev.opendungeon.core.network.dto.ImageModelDto
import dev.opendungeon.core.network.toDataError
import dev.opendungeon.domain.cover.CoverModels
import dev.opendungeon.domain.cover.ImageModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/**
 * The cover model as a preference on this phone, and the models OpenRouter paints with, read once per run of the app
 * and kept: the list changes rarely, and painting needs it to know which shapes a model takes.
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class OpenRouterCoverModels(context: Context, private val api: OpenRouterApi, private val keys: ApiKeyStore) :
    CoverModels {

    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val reading = Mutex()
    private var listed: List<ImageModel>? = null

    override val chosen: Flow<ModelId> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == CHOSEN) trySend(current())
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        send(current())
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate().distinctUntilChanged()

    override suspend fun choose(id: ModelId): Outcome<Unit, DataError> {
        val written = withContext(Dispatchers.IO) { preferences.edit().putString(CHOSEN, id.value).commit() }
        return if (written) {
            Outcome.Success(
                Unit,
            )
        } else {
            Outcome.Failure(DataError.Storage(StorageError.Failed(IOException())))
        }
    }

    override suspend fun offered(): Outcome<List<ImageModel>, DataError> = reading.withLock {
        listed?.let { return@withLock Outcome.Success(it) }
        val key = keys.apiKey.first() ?: return@withLock Outcome.Failure(DataError.MissingApiKey)
        when (val read = api.listImageModels(key)) {
            is Outcome.Failure -> Outcome.Failure(read.error.toDataError())
            is Outcome.Success -> Outcome.Success(
                read.value.filter(::paintsFromWords).map(::toModel).also {
                    listed = it
                },
            )
        }
    }

    /** The shapes [model] paints in, or none when it does not say or the list cannot be read. */
    internal suspend fun aspectRatios(model: ModelId): List<String> =
        (offered() as? Outcome.Success)?.value?.firstOrNull { it.id == model }?.aspectRatios.orEmpty()

    private fun current(): ModelId = preferences.getString(CHOSEN, null)?.let(::ModelId) ?: CoverModels.DEFAULT

    private companion object {
        const val PREFERENCES = "covers"
        const val CHOSEN = "model"
        const val ASPECT_RATIO = "aspect_ratio"
        const val INPUT_REFERENCES = "input_references"

        /** A model that paints an image from words alone, not one that only edits an image it is given. */
        fun paintsFromWords(model: ImageModelDto): Boolean {
            val outputs = model.architecture?.outputModalities
            val needsImage = (model.supportedParameters[INPUT_REFERENCES]?.min ?: 0.0) >= 1.0
            return (outputs == null || "image" in outputs) && !needsImage
        }

        fun toModel(model: ImageModelDto) = ImageModel(
            id = ModelId(model.id),
            name = model.name,
            aspectRatios = model.supportedParameters[ASPECT_RATIO]?.values.orEmpty()
                .mapNotNull { it.jsonPrimitive.contentOrNull },
        )
    }
}
