package dev.opendungeon.data.generation

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.ToolCall
import dev.opendungeon.domain.generation.ToolMessage
import dev.opendungeon.domain.generation.ToolParameter
import dev.opendungeon.domain.generation.ToolParameterType
import dev.opendungeon.domain.generation.ToolReply
import dev.opendungeon.domain.generation.ToolRequest
import dev.opendungeon.domain.generation.ToolSpec
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class KoogToolGeneratorTest {

    private val find = ToolSpec(
        name = "find_facts",
        description = "Finds ledger facts about someone.",
        parameters = listOf(
            ToolParameter("who", "Cast ids", ToolParameterType.ListOf(ToolParameterType.Text)),
            ToolParameter("limit", "At most this many", ToolParameterType.Integer, required = false),
        ),
    )

    private fun request(conversation: List<ToolMessage>) = ToolRequest(
        model = aiModel(parameters = setOf("tools", "tool_choice")),
        conversation = conversation,
        tools = listOf(find),
    )

    private fun callCompletion(): String =
        """{"id":"gen-3","object":"chat.completion","created":1764100000,"model":"nous/hermes-4-405b",""" +
            """"choices":[{"index":0,"message":{"role":"assistant","content":null,"tool_calls":[""" +
            """{"id":"call_1","type":"function",""" +
            """"function":{"name":"find_facts","arguments":"{\"who\":[\"mara\"]}"}}""" +
            """]},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":40,"completion_tokens":12,"total_tokens":52}}"""

    @Test
    fun `the tools go out as functions, and the calls come back`() = runTest {
        val openRouter = ScriptedOpenRouter(json(callCompletion()))
        val keys = FakeApiKeyStore()

        val result = KoogToolGenerator(openRouter.executor(keys), keys)
            .next(request(listOf(ToolMessage.Chat(ChatMessage.User("What does Mara know?")))))

        val reply = assertIs<Outcome.Success<ToolReply>>(result).value
        assertEquals(listOf(ToolCall("call_1", "find_facts", """{"who":["mara"]}""")), reply.calls)
        assertEquals(40, reply.usage?.promptTokens)
        val function = openRouter.body(
            0,
        ).getValue("tools").jsonArray.single().jsonObject.getValue("function").jsonObject
        assertEquals("find_facts", function.getValue("name").jsonPrimitive.content)
        val parameters = function.getValue("parameters").jsonObject
        assertEquals(listOf("who"), parameters.getValue("required").jsonArray.map { it.jsonPrimitive.content })
        assertEquals(
            "true",
            openRouter.body(0).getValue("provider").jsonObject.getValue("require_parameters").jsonPrimitive.content,
        )
    }

    @Test
    fun `calls and their results are replayed as tool_calls and tool messages`() = runTest {
        val openRouter = ScriptedOpenRouter(json(completion("Mara knows about the key.")))
        val keys = FakeApiKeyStore()
        val call = ToolCall("call_1", "find_facts", """{"who":["mara"]}""")

        val result = KoogToolGenerator(openRouter.executor(keys), keys).next(
            request(
                listOf(
                    ToolMessage.Chat(ChatMessage.User("What does Mara know?")),
                    ToolMessage.Calls(text = "", calls = listOf(call)),
                    ToolMessage.Result("call_1", "find_facts", "[f2] Mara has the brass key."),
                ),
            ),
        )

        assertEquals("Mara knows about the key.", assertIs<Outcome.Success<ToolReply>>(result).value.text)
        val messages = openRouter.body(0).getValue("messages").jsonArray.map { it.jsonObject }
        assertEquals(listOf("user", "assistant", "tool"), messages.map { it.getValue("role").jsonPrimitive.content })
        val replayed = messages[1].getValue("tool_calls").jsonArray.single().jsonObject
        assertEquals("call_1", replayed.getValue("id").jsonPrimitive.content)
        assertEquals("call_1", messages[2].getValue("tool_call_id").jsonPrimitive.content)
        assertEquals("[f2] Mara has the brass key.", messages[2].getValue("content").jsonPrimitive.content)
    }

    @Test
    fun `no key means no request`() = runTest {
        val openRouter = ScriptedOpenRouter()
        val keys = FakeApiKeyStore(initial = null)

        val result = KoogToolGenerator(openRouter.executor(keys), keys)
            .next(request(listOf(ToolMessage.Chat(ChatMessage.User("Hello")))))

        assertEquals(Outcome.Failure(GenerationError.Access(DataError.MissingApiKey)), result)
        assertEquals(0, openRouter.requestCount)
    }
}
