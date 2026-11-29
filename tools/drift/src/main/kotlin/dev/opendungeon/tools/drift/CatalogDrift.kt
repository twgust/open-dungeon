package dev.opendungeon.tools.drift

import dev.opendungeon.core.model.ModelParameter
import dev.opendungeon.core.model.ReasoningEffort
import dev.opendungeon.core.network.OpenRouterJson
import dev.opendungeon.core.network.dto.EndpointsResponseDto
import dev.opendungeon.core.network.dto.ModelDto
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

/** What a check found: [findings] are drift the app must take up, [notes] what it already copes with. */
internal data class Drift(val findings: List<String> = emptyList(), val notes: List<String> = emptyList()) {
    operator fun plus(other: Drift) = Drift(findings + other.findings, notes + other.notes)
}

/**
 * Reads OpenRouter's responses the way the app does, with [OpenRouterJson] and the app's DTOs, and says where they no
 * longer fit. Additions never count: the versioning policy lets OpenRouter add fields at any time, and the app ignores
 * them. What counts is a response the app cannot decode, a field it reads that most models stopped sending, a
 * parameter or reasoning effort it has no name for, and no model left that serves chat.
 */
internal object CatalogDrift {

    const val CHAT_PATH: String = "/api/v1/chat/completions"

    /** Below this share of models, a field the app reads has gone missing rather than being optional. */
    private const val MIN_SHARE = 0.5

    private const val PERCENT = 100.0

    /** The fields of a model the app reads beyond `id`, `name` and `pricing`, which decoding already demands. */
    private val MODEL_FIELDS = listOf(
        "context_length",
        "architecture.input_modalities",
        "architecture.output_modalities",
        "top_provider.context_length",
        "top_provider.max_completion_tokens",
        "supported_parameters",
        "default_parameters",
        "endpoints",
    )

    private val ENDPOINT_FIELDS = listOf("context_length", "max_completion_tokens", "supported_parameters")

    private val EFFORTS = (ReasoningEffort.All + ReasoningEffort.None).mapTo(HashSet()) { it.wireName }

    /** Checks a `GET /models` or `/models/user` page. */
    fun models(body: String): Drift {
        val models = rawList(body, "data") ?: return Drift(findings = listOf("The models page has no `data` list"))
        if (models.isEmpty()) return Drift(findings = listOf("The models page lists no models"))
        val decoded = models.map { raw -> raw to decode<ModelDto>(raw) }
        val failed = decoded.mapNotNull { (raw, model) ->
            model.exceptionOrNull()?.let {
                "Model ${raw.id()} no longer decodes: ${it.message?.lineSequence()?.first()}"
            }
        }
        val readable = decoded.mapNotNull { (_, model) -> model.getOrNull() }
        val unpriced = readable.filter { it.pricing.prompt.toBigDecimalOrNull() == null }
        val chat = readable.count { it.endpoints?.contains(CHAT_PATH) ?: true }
        return Drift(
            findings = failed +
                missing(models, MODEL_FIELDS, "models") +
                unknownParameters(readable.flatMap(ModelDto::supportedParameters)) +
                unknownEfforts(models) +
                listOfNotNull("No model serves $CHAT_PATH, so the app would offer none".takeIf { chat == 0 }),
            notes = listOfNotNull(
                "${models.size} models, $chat of them for chat",
                "${unpriced.size} models with a price the app shows as unknown".takeIf { unpriced.isNotEmpty() },
            ),
        )
    }

    /** Checks a `GET /models/{author}/{slug}/endpoints` response. */
    fun endpoints(body: String): Drift {
        val decoded = decode<EndpointsResponseDto>(OpenRouterJson.parseToJsonElement(body))
        val response = decoded.getOrElse {
            return Drift(
                findings = listOf("The endpoints response no longer decodes: ${it.message?.lineSequence()?.first()}"),
            )
        }
        val raw = rawList(body, "data", "endpoints").orEmpty()
        return Drift(
            findings = missing(raw, ENDPOINT_FIELDS, "endpoints of ${response.data.id}") +
                unknownParameters(response.data.endpoints.flatMap { it.supportedParameters }),
            notes = listOf("${response.data.endpoints.size} endpoints for ${response.data.id}"),
        )
    }

    private inline fun <reified T> decode(raw: JsonElement): Result<T> = try {
        Result.success(OpenRouterJson.decodeFromJsonElement<T>(raw))
    } catch (e: SerializationException) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    }

    /** The objects at [path] in [body], or `null` when the body does not hold a list there. */
    private fun rawList(body: String, vararg path: String): List<JsonObject>? {
        var at: JsonElement = runCatching { OpenRouterJson.parseToJsonElement(body) }.getOrNull() ?: return null
        for (key in path) at = (at as? JsonObject)?.get(key) ?: return null
        return (at as? JsonArray)?.filterIsInstance<JsonObject>()
    }

    private fun missing(items: List<JsonObject>, fields: List<String>, what: String): List<String> =
        if (items.isEmpty()) {
            emptyList()
        } else {
            fields.mapNotNull { field ->
                val share = items.count { it.at(field) != null }.toDouble() / items.size
                "`$field` is missing from ${percent(1 - share)} of the $what".takeIf { share < MIN_SHARE }
            }
        }

    private fun unknownParameters(names: List<String>): List<String> {
        val unknown = names.filter { ModelParameter.fromWireName(it) is ModelParameter.Unknown }
            .groupingBy { it }.eachCount()
        return unknown.entries.sortedByDescending { it.value }.map { (name, count) ->
            "Parameter `$name`, listed $count times, has no ModelParameter.Known entry"
        }
    }

    private fun unknownEfforts(models: List<JsonObject>): List<String> {
        val efforts = models.flatMap { model ->
            (model.at("reasoning.supported_efforts") as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }
        return efforts.filterNot(EFFORTS::contains).distinct().map {
            "Reasoning effort `$it` is not in ReasoningEffort.All"
        }
    }

    /** The value at a dotted [path], or `null` when it is absent or JSON `null`. */
    private fun JsonObject.at(path: String): JsonElement? =
        path.split('.').fold<String, JsonElement?>(this) { at, key -> (at as? JsonObject)?.get(key) }
            ?.takeUnless { it is JsonNull }

    private fun JsonObject.id(): String = (get("id") as? JsonPrimitive)?.contentOrNull ?: "without an id"

    private fun percent(share: Double) = "%.0f%%".format(share * PERCENT)
}
