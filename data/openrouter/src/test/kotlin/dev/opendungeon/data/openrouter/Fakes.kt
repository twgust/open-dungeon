package dev.opendungeon.data.openrouter

import dev.opendungeon.core.credentials.ApiKeyStore
import dev.opendungeon.core.model.ApiKey
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.network.NetworkResult
import dev.opendungeon.core.network.OpenRouterApi
import dev.opendungeon.core.network.dto.CurrentKeyDto
import dev.opendungeon.core.network.dto.ImageModelDto
import dev.opendungeon.core.network.dto.ImageRequestDto
import dev.opendungeon.core.network.dto.ImageResponseDto
import dev.opendungeon.core.network.dto.ModelEndpointsDto
import dev.opendungeon.core.network.dto.ModelsPageDto
import kotlinx.coroutines.flow.MutableStateFlow

internal val VALID_KEY_TEXT = "sk-or-v1-" + "cd".repeat(32)
internal val VALID_KEY = requireNotNull(ApiKey.parse(VALID_KEY_TEXT))

/** [broken] makes every write and clear fail the way a full or locked device does. */
internal class FakeApiKeyStore(initial: ApiKey? = null, private val broken: Boolean = false) : ApiKeyStore {
    override val apiKey = MutableStateFlow(initial)

    override suspend fun write(apiKey: ApiKey): Outcome<Unit, DataError.KeyStorage> = stored {
        this.apiKey.value = apiKey
    }

    override suspend fun clear(): Outcome<Unit, DataError.KeyStorage> = stored { apiKey.value = null }

    private inline fun stored(change: () -> Unit): Outcome<Unit, DataError.KeyStorage> =
        if (broken) Outcome.Failure(DataError.KeyStorage) else Outcome.Success(change())
}

internal class FakeOpenRouterApi(
    private val pages: (offset: Int) -> NetworkResult<ModelsPageDto> = { error("unexpected listModelsForKey") },
    private val key: () -> NetworkResult<CurrentKeyDto> = { error("unexpected getCurrentKey") },
    private val endpoints: (
        modelId: String,
    ) -> NetworkResult<ModelEndpointsDto> = { error("unexpected listEndpoints") },
    private val category: (
        category: String,
    ) -> NetworkResult<ModelsPageDto> = { error("unexpected listModelsInCategory") },
) : OpenRouterApi {
    val requestedOffsets = mutableListOf<Int>()
    val requestedSorts = mutableListOf<String?>()
    val requestedEndpoints = mutableListOf<String>()
    val requestedCategories = mutableListOf<String>()

    override suspend fun listModelsForKey(
        apiKey: ApiKey,
        offset: Int,
        limit: Int,
        sort: String?,
    ): NetworkResult<ModelsPageDto> {
        requestedOffsets += offset
        requestedSorts += sort
        return pages(offset)
    }

    override suspend fun listModelsInCategory(apiKey: ApiKey, category: String): NetworkResult<ModelsPageDto> {
        requestedCategories += category
        return category(category)
    }

    override suspend fun listEndpoints(apiKey: ApiKey, modelId: String): NetworkResult<ModelEndpointsDto> {
        requestedEndpoints += modelId
        return endpoints(modelId)
    }

    override suspend fun getCurrentKey(apiKey: ApiKey): NetworkResult<CurrentKeyDto> = key()

    override suspend fun listImageModels(apiKey: ApiKey): NetworkResult<List<ImageModelDto>> =
        error("unexpected listImageModels")

    override suspend fun generateImage(apiKey: ApiKey, request: ImageRequestDto): NetworkResult<ImageResponseDto> =
        error("unexpected generateImage")
}
