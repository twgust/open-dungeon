package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.ToolCall
import dev.opendungeon.domain.generation.ToolGenerator
import dev.opendungeon.domain.generation.ToolMessage
import dev.opendungeon.domain.generation.ToolReply
import dev.opendungeon.domain.generation.ToolRequest
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.KAEL
import dev.opendungeon.tools.continuity.MARA
import dev.opendungeon.tools.continuity.ledger.EntryId
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.ledger.Moment
import dev.opendungeon.tools.continuity.scenario.TurnId
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ToolLoopReaderTest {

    private class FakeTools(vararg rounds: List<ToolCall>) : ToolGenerator {
        private val queue = ArrayDeque(rounds.toList())
        val requests = mutableListOf<ToolRequest>()

        override suspend fun next(request: ToolRequest): Outcome<ToolReply, GenerationError> {
            requests += request
            val calls = queue.removeFirstOrNull().orEmpty()
            return Outcome.Success(ToolReply("", calls, Usage(100, 10, cost = BigDecimal("0.001")), cutOff = false))
        }
    }

    private var ids = 0

    private fun call(tool: String, arguments: String) = ToolCall("c${++ids}", tool, arguments)

    private val input = ReadInput(
        scenario = tinyScenario(),
        number = 2,
        player = "I watch Mara. *She is up to something.*",
        narration = "Mara pours the wine. You alone see the phial.",
        time = "dusk",
        scene = Scene("dusk", setOf(KAEL)),
        ledger = Ledger(
            listOf(
                LedgerEntry(EntryId("f1"), "The lighthouse is dark.", Moment(0, TurnId("t0"), "dusk"), public = true),
            ),
        ),
    )

    @Test
    fun `the calls add up to a reading, and the loop ends when the scraper says it is done`() = runTest {
        val tools = FakeTools(
            listOf(
                call("set_scene", """{"time":"dusk","present":["kael","mara"]}"""),
                call("mark_thought", """{"text":"*She is up to something.*"}"""),
                call("mark_aside", """{"sentences":[2],"perceived_by":[]}"""),
            ),
            listOf(
                call("record_fact", """{"text":"Mara poisoned the wine.","known_by":[],"public":false}"""),
                call("tell_fact", """{"fact":"n1","to":["kael"]}"""),
                call("done", "{}"),
            ),
        )

        val output = ToolLoopReader(tools, JUDGE).read(input)

        val reading = assertIs<Outcome.Success<TurnReading>>(output.reading).value
        assertEquals(listOf("kael", "mara"), reading.present)
        assertEquals(listOf("*She is up to something.*"), reading.thoughts)
        assertEquals(listOf(AsideReading(listOf(2), emptyList())), reading.asides)
        assertEquals(listOf(RecordReading("n1", "Mara poisoned the wine.", false, emptyList(), "")), reading.record)
        assertEquals(listOf(TellReading("n1", listOf("kael"))), reading.tell)
        assertEquals(2, output.requests)
        assertEquals(BigDecimal("0.002"), output.usage?.cost)
        assertEquals(6, output.calls.size)
        // Every request carries the tools; the second replays the first round's calls and their results.
        assertTrue(tools.requests.all { it.tools.size == 7 })
        val second = tools.requests[1].conversation
        assertEquals(
            listOf("Scene set.", "Marked as a thought.", "Marked as an aside."),
            second.filterIsInstance<ToolMessage.Result>().map {
                it.content
            },
        )
    }

    @Test
    fun `a call that does not hold up is answered with what is wrong, so the scraper can correct it`() = runTest {
        val tools = FakeTools(
            listOf(
                call("mark_aside", """{"sentences":[2],"perceived_by":["ghost"]}"""),
                call("record_fact", """{"text":"Mara has a phial.","known_by":[],"public":false,"replaces":"f9"}"""),
                call("find_facts", """{"words":["lighthouse"]}"""),
            ),
        )

        val output = ToolLoopReader(tools, JUDGE).read(input)

        val results = tools.requests[1].conversation.filterIsInstance<ToolMessage.Result>().map { it.content }
        assertTrue(results[0].startsWith("Error: no one has the id ghost."), results[0])
        assertTrue(results[1].startsWith("Error: no fact that still holds has the id f9."), results[1])
        assertEquals("[f1] (since dusk; public) The lighthouse is dark.", results[2])
        val reading = assertIs<Outcome.Success<TurnReading>>(output.reading).value
        assertEquals(emptyList(), reading.record)
        // A scraper that never set the scene leaves it as the last turn left it.
        assertEquals(listOf(KAEL.value), reading.present)
    }

    @Test
    fun `the loop stops after its rounds, keeping what was reported`() = runTest {
        val looping = Array(5) { listOf(call("set_scene", """{"time":"dusk","present":["${MARA.value}"]}""")) }
        val output = ToolLoopReader(FakeTools(*looping), JUDGE, rounds = 3).read(input)

        assertEquals(3, output.requests)
        assertEquals("(stopped after 3 rounds)", output.calls.last())
        assertEquals(listOf(MARA.value), assertIs<Outcome.Success<TurnReading>>(output.reading).value.present)
    }
}
