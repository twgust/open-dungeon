package dev.opendungeon.data.generation

import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.http.client.KoogHttpClientException
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.LLMClientException
import ai.koog.prompt.executor.clients.openrouter.OpenRouterParams
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.MessagePart
import dev.opendungeon.core.credentials.ApiKeyStore
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.data.generation.di.OpenRouterExecutor
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.ToolCall
import dev.opendungeon.domain.generation.ToolGenerator
import dev.opendungeon.domain.generation.ToolMessage
import dev.opendungeon.domain.generation.ToolParameter
import dev.opendungeon.domain.generation.ToolParameterType
import dev.opendungeon.domain.generation.ToolReply
import dev.opendungeon.domain.generation.ToolRequest
import dev.opendungeon.domain.generation.ToolSpec
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import ai.koog.agents.core.tools.ToolParameterType as KoogParameterType

/** OpenRouter's normalised `finish_reason` for an answer cut off at the token limit. */
private const val FINISH_LENGTH = "length"

/**
 * Tool calling through Koog's executor, on the same OpenRouter client as text and structured output: Koog
 * turns the tools into OpenAI-style function definitions and the conversation into `tool_calls` and `tool`
 * messages, as OpenRouter's chat completions expect.
 */
@Inject
@ContributesBinding(AppScope::class)
public class KoogToolGenerator(
    @OpenRouterExecutor private val executor: PromptExecutor,
    private val keys: ApiKeyStore,
) : ToolGenerator {

    override suspend fun next(request: ToolRequest): Outcome<ToolReply, GenerationError> {
        if (keys.apiKey.first() == null) return Outcome.Failure(GenerationError.Access(DataError.MissingApiKey))
        // Tools are a parameter like any other: only a provider that takes every one sent may answer.
        val params = request.tuning.toOpenRouterParams(request.model, request.sessionId, requireParameters = true)
        val reply = try {
            executor.execute(
                prompt = request.conversation.toToolPrompt(params),
                model = request.model.toLLModel(),
                tools = request.tools.map { it.toDescriptor() },
            )
        } catch (e: LLMClientException) {
            return failureOf(e)
        } catch (e: KoogHttpClientException) {
            return failureOf(e)
        }
        // A provider that sends a call without an id still gets one, so its result can answer it.
        val calls = reply.parts.filterIsInstance<MessagePart.Tool.Call>()
            .mapIndexed { index, call -> ToolCall(call.id ?: "call_$index", call.tool, call.args) }
        val text = reply.parts.filterIsInstance<MessagePart.Text>().joinToString(separator = "") { it.text }
        return Outcome.Success(
            ToolReply(
                text = text,
                calls = calls,
                usage = reply.metaInfo.toUsage(),
                cutOff = reply.finishReason == FINISH_LENGTH,
            ),
        )
    }

    private fun failureOf(e: Exception): Outcome.Failure<GenerationError> =
        Outcome.Failure(e.toGenerationErrorOrNull() ?: throw e)

    private companion object {
        const val PROMPT_ID = "tools"

        fun List<ToolMessage>.toToolPrompt(params: OpenRouterParams): Prompt = prompt(PROMPT_ID, params) {
            for (message in this@toToolPrompt) {
                when (message) {
                    is ToolMessage.Chat -> when (val chat = message.message) {
                        is ChatMessage.System -> system(chat.text)
                        is ChatMessage.User -> user(chat.text)
                        is ChatMessage.Assistant -> assistant(chat.text)
                    }
                    is ToolMessage.Calls -> {
                        if (message.text.isNotEmpty()) assistant(message.text)
                        message.calls.forEach {
                            toolCall(MessagePart.Tool.Call(id = it.id, tool = it.tool, args = it.arguments))
                        }
                    }
                    is ToolMessage.Result ->
                        toolResult(
                            MessagePart.Tool.Result(id = message.callId, tool = message.tool, output = message.content),
                        )
                }
            }
        }

        fun ToolSpec.toDescriptor(): ToolDescriptor = ToolDescriptor(
            name = name,
            description = description,
            requiredParameters = parameters.filter { it.required }.map { it.toDescriptor() },
            optionalParameters = parameters.filterNot { it.required }.map { it.toDescriptor() },
        )

        fun ToolParameter.toDescriptor() = ToolParameterDescriptor(name, description, type.toKoog())

        fun ToolParameterType.toKoog(): KoogParameterType = when (this) {
            ToolParameterType.Text -> KoogParameterType.String
            ToolParameterType.Integer -> KoogParameterType.Integer
            ToolParameterType.Flag -> KoogParameterType.Boolean
            is ToolParameterType.ListOf -> KoogParameterType.List(item.toKoog())
        }
    }
}
