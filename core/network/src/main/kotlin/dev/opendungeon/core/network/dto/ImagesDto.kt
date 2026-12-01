@file:OptIn(ExperimentalSerializationApi::class)

package dev.opendungeon.core.network.dto

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Mirrors the Images API in https://openrouter.ai/docs/guides/overview/multimodal/image-generation and
// https://openrouter.ai/docs/api/api-reference/images/list-image-generation-models (checked 2026-12-01).
// Only fields the app reads or sends are declared.

@Serializable
public data class ImageModelsResponseDto(val data: List<ImageModelDto> = emptyList())

@Serializable
public data class ImageModelDto(
    val id: String,
    val name: String = id,
    val architecture: ImageArchitectureDto? = null,
    /**
     * Each request field the model takes, by name, with what it accepts: `{"type": "enum", "values": [...]}`,
     * `{"type": "range", "min": .., "max": ..}` or `{"type": "boolean"}`. A field left out is not supported. A union
     * over the model's providers.
     */
    @SerialName("supported_parameters") val supportedParameters: Map<String, ImageParameterDto> = emptyMap(),
)

@Serializable
public data class ImageArchitectureDto(
    @SerialName("input_modalities") val inputModalities: List<String> = emptyList(),
    @SerialName("output_modalities") val outputModalities: List<String> = emptyList(),
)

@Serializable
public data class ImageParameterDto(
    val type: String,
    val values: List<JsonElement> = emptyList(),
    val min: Double? = null,
    val max: Double? = null,
)

/** `POST /images`. Fields left `null` are not sent, so a model that does not take them is never handed them. */
@Serializable
public data class ImageRequestDto(
    val model: String,
    val prompt: String,
    @SerialName("aspect_ratio") val aspectRatio: String? = null,
    val resolution: String? = null,
    @SerialName("output_format") val outputFormat: String? = null,
    /** `b64_json` puts the image in the response, so nothing has to be fetched before its link expires. */
    @EncodeDefault @SerialName("response_format") val responseFormat: String = "b64_json",
)

@Serializable
public data class ImageResponseDto(val data: List<ImageDataDto> = emptyList(), val usage: ImageUsageDto? = null)

/** One image: inline as base64 without a `data:` prefix, or behind a signed link that expires within a day. */
@Serializable
public data class ImageDataDto(
    @SerialName("b64_json") val base64: String? = null,
    val url: String? = null,
    @SerialName("media_type") val mediaType: String? = null,
)

@Serializable
public data class ImageUsageDto(val cost: Double? = null)
