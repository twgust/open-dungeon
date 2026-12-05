package dev.opendungeon.core.network

import dev.opendungeon.core.model.ApiKey
import dev.opendungeon.core.network.dto.CurrentKeyDto
import dev.opendungeon.core.network.dto.ImageModelDto
import dev.opendungeon.core.network.dto.ImageRequestDto
import dev.opendungeon.core.network.dto.ImageResponseDto
import dev.opendungeon.core.network.dto.ModelEndpointsDto
import dev.opendungeon.core.network.dto.ModelsPageDto

/**
 * The slice of the OpenRouter REST API (v1) the app uses outside of inference.
 *
 * The key is passed per call rather than read from ambient state: the same client validates a
 * candidate key before it is stored and serves the stored key afterwards.
 */
public interface OpenRouterApi {

    /**
     * `GET /models/user`: the text-output models this key may use, after the player's provider
     * preferences, privacy settings and guardrails are applied. Paginated by [offset] and [limit] (max 1000).
     *
     * @param sort one of the documented `sort` values, ranking the list server side; `null` keeps
     *   OpenRouter's default order.
     */
    public suspend fun listModelsForKey(
        apiKey: ApiKey,
        offset: Int,
        limit: Int,
        sort: String?,
    ): NetworkResult<ModelsPageDto>

    /**
     * `GET /models?category=`: OpenRouter's usage shortlist for [category], the 20 or so models most used for it over
     * the past week. Unlike [listModelsForKey] it is not narrowed to what the key may use, and it is not paginated.
     */
    public suspend fun listModelsInCategory(apiKey: ApiKey, category: String): NetworkResult<ModelsPageDto>

    /**
     * `GET /models/{author}/{slug}/endpoints`: every provider serving [modelId], each with its own
     * parameters, limits and prices. [modelId] is a catalog id such as `deepseek/deepseek-chat-v3.1`.
     */
    public suspend fun listEndpoints(apiKey: ApiKey, modelId: String): NetworkResult<ModelEndpointsDto>

    /** `GET /key`: label, usage and limits of [apiKey]. A 401 means the key is not valid. */
    public suspend fun getCurrentKey(apiKey: ApiKey): NetworkResult<CurrentKeyDto>

    /** `GET /images/models`: every model the Images API paints with, and the request fields each takes. */
    public suspend fun listImageModels(apiKey: ApiKey): NetworkResult<List<ImageModelDto>>

    /**
     * `POST /images`: paints what [request] asks for. A painting takes far longer than a catalog call, so it has the
     * generation timeout, not the REST one. A completed painting is billed even when nobody waits for it.
     */
    public suspend fun generateImage(apiKey: ApiKey, request: ImageRequestDto): NetworkResult<ImageResponseDto>

    public companion object {
        public const val MAX_PAGE_SIZE: Int = 1000
    }
}
