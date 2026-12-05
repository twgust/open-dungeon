package dev.opendungeon.core.network

import dev.opendungeon.core.model.ApiKey
import dev.opendungeon.core.model.map
import dev.opendungeon.core.network.di.OpenRouterHttpClient
import dev.opendungeon.core.network.dto.CurrentKeyDto
import dev.opendungeon.core.network.dto.CurrentKeyResponseDto
import dev.opendungeon.core.network.dto.EndpointsResponseDto
import dev.opendungeon.core.network.dto.ImageModelDto
import dev.opendungeon.core.network.dto.ImageModelsResponseDto
import dev.opendungeon.core.network.dto.ImageRequestDto
import dev.opendungeon.core.network.dto.ImageResponseDto
import dev.opendungeon.core.network.dto.ModelEndpointsDto
import dev.opendungeon.core.network.dto.ModelsPageDto
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.path

@Inject
@ContributesBinding(AppScope::class)
public class KtorOpenRouterApi(
    @OpenRouterHttpClient baseClient: HttpClient,
) : OpenRouterApi {

    private val client = baseClient.forRest()

    override suspend fun listModelsForKey(
        apiKey: ApiKey,
        offset: Int,
        limit: Int,
        sort: String?,
    ): NetworkResult<ModelsPageDto> {
        require(offset >= 0) { "offset must be >= 0, was $offset" }
        require(limit in 1..OpenRouterApi.MAX_PAGE_SIZE) {
            "limit must be in 1..${OpenRouterApi.MAX_PAGE_SIZE}, was $limit"
        }
        return client.safeRequest {
            method = HttpMethod.Get
            url { path("models", "user") }
            bearerAuth(apiKey.value)
            parameter("offset", offset)
            parameter("limit", limit)
            sort?.let { parameter("sort", it) }
        }
    }

    override suspend fun listModelsInCategory(apiKey: ApiKey, category: String): NetworkResult<ModelsPageDto> =
        client.safeRequest {
            method = HttpMethod.Get
            url { path("models") }
            bearerAuth(apiKey.value)
            parameter("category", category)
        }

    override suspend fun listEndpoints(apiKey: ApiKey, modelId: String): NetworkResult<ModelEndpointsDto> {
        val author = modelId.substringBefore('/')
        val slug = modelId.substringAfter('/', missingDelimiterValue = "")
        require(author.isNotEmpty() && slug.isNotEmpty()) { "not an author/slug model id: $modelId" }
        return client.safeRequest<EndpointsResponseDto> {
            method = HttpMethod.Get
            // Each part is one encoded segment, so a slug's ':free' or '.' cannot change the path.
            url { path("models", author, slug, "endpoints") }
            bearerAuth(apiKey.value)
        }.map(EndpointsResponseDto::data)
    }

    override suspend fun getCurrentKey(apiKey: ApiKey): NetworkResult<CurrentKeyDto> =
        client.safeRequest<CurrentKeyResponseDto> {
            method = HttpMethod.Get
            url { path("key") }
            bearerAuth(apiKey.value)
        }.map(CurrentKeyResponseDto::data)

    override suspend fun listImageModels(apiKey: ApiKey): NetworkResult<List<ImageModelDto>> =
        client.safeRequest<ImageModelsResponseDto> {
            method = HttpMethod.Get
            url { path("images", "models") }
            bearerAuth(apiKey.value)
        }.map(ImageModelsResponseDto::data)

    override suspend fun generateImage(apiKey: ApiKey, request: ImageRequestDto): NetworkResult<ImageResponseDto> =
        client.safeRequest {
            method = HttpMethod.Post
            url { path("images") }
            bearerAuth(apiKey.value)
            timeout { requestTimeoutMillis = OpenRouter.GenerationTimeout.inWholeMilliseconds }
            contentType(ContentType.Application.Json)
            setBody(request)
        }
}
