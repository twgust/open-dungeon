package dev.opendungeon.domain.generation

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning

/**
 * One step of a tool-calling conversation: the model answers in text, asks for tools to be called, or both.
 *
 * The caller runs the loop: it calls the tools the reply asks for, adds the reply and the results to the
 * conversation, and asks again, until the model stops calling tools or the caller stops it. Only models whose
 * catalog entry lists `tools` take part; OpenRouter routes the request to a provider that supports them.
 */
public interface ToolGenerator {
    public suspend fun next(request: ToolRequest): Outcome<ToolReply, GenerationError>
}

/**
 * @property tools what the model may call. OpenRouter checks them against every request of a loop, so they
 *   go with each one, unchanged.
 */
public data class ToolRequest(
    val model: AiModel,
    val conversation: List<ToolMessage>,
    val tools: List<ToolSpec>,
    val tuning: Tuning = Tuning.Untouched,
    val sessionId: String? = null,
) {
    init {
        require(conversation.isNotEmpty()) { "A request needs at least one message" }
        require(tools.isNotEmpty()) { "A tool request needs at least one tool" }
        require(tools.map { it.name }.distinct().size == tools.size) { "Each tool has its own name" }
    }
}

/** A message of a tool-calling conversation. */
public sealed interface ToolMessage {
    /** An ordinary message: instructions, the user's words, or text the model said. */
    public data class Chat(val message: ChatMessage) : ToolMessage

    /** A reply that asked for tools, replayed as history so the results that follow have their calls. */
    public data class Calls(val text: String, val calls: List<ToolCall>) : ToolMessage {
        init {
            require(calls.isNotEmpty()) { "A reply that called tools called at least one" }
        }
    }

    /** What a call returned, answering the call with the same [callId]. */
    public data class Result(val callId: String, val tool: String, val content: String) : ToolMessage
}

/** A call the model asked for. [arguments] is the JSON object the model wrote, as text, unchecked. */
public data class ToolCall(val id: String, val tool: String, val arguments: String)

/** A tool the model may call, described the way the model reads it. */
public data class ToolSpec(val name: String, val description: String, val parameters: List<ToolParameter>) {
    init {
        require(name.matches(NAME)) { "A tool name is letters, digits, _ and -, not '$name'" }
        require(parameters.map { it.name }.distinct().size == parameters.size) { "Each parameter has its own name" }
    }

    private companion object {
        val NAME = Regex("""[A-Za-z0-9_-]{1,64}""")
    }
}

public data class ToolParameter(
    val name: String,
    val description: String,
    val type: ToolParameterType,
    val required: Boolean = true,
)

/** The shapes a parameter can take: enough for tools that read and write plain records. */
public sealed interface ToolParameterType {
    public data object Text : ToolParameterType

    public data object Integer : ToolParameterType

    public data object Flag : ToolParameterType

    public data class ListOf(val item: ToolParameterType) : ToolParameterType
}

/**
 * The model's step. [calls] empty means it is done; [cutOff] means it stopped at the token limit, so a call
 * it was writing may be missing.
 */
public data class ToolReply(val text: String, val calls: List<ToolCall>, val usage: Usage?, val cutOff: Boolean)
