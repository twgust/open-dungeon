package dev.opendungeon.tools.continuity.app

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.tools.continuity.KAEL
import dev.opendungeon.tools.continuity.MARA
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.scrape.ScrapeTrace
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The tiny scenario played through the app's own reader and ledger, with the model's answers scripted: what
 * the layers are shown is what the shared fold made of them.
 */
class AppReaderKnowledgeTest {

    /** Answers each read with the next reading, in the app reader's own wire format, and keeps every prompt. */
    private class ScriptedReadings(private val answers: List<String>) : StructuredGenerator {
        val prompts = mutableListOf<String>()

        override suspend fun <T> generate(request: StructuredRequest<T>): Outcome<T, GenerationError> {
            prompts += request.messages.joinToString("\n") { it.text }
            val answer = answers.getOrNull(prompts.lastIndex) ?: return Outcome.Failure(GenerationError.Interrupted)
            return Outcome.Success(Json.decodeFromString(request.serializer, answer))
        }
    }

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "id${++next}"
    }

    private fun record(
        text: String,
        about: String = "",
        public: Boolean = false,
        knownBy: String = "",
        replaces: String = "",
    ) = """{"key":"n1","text":"$text","about":[$about],"involved":[],"property":"",""" +
        """"public":$public,"visible":false,""" +
        """"knownBy":[$knownBy],"unsureOf":[],"concerns":[],"replaces":"$replaces"}"""

    private fun reading(time: String, present: String, vararg records: String) =
        """{"time":"$time","newcomers":[],"present":[$present],"record":[${records.joinToString(",")}],"tell":[]}"""

    // Kael is c1 and Mara c2, in the cast's order; facts are f1 onward in the order they were written.
    private val readings = listOf(
        reading("night", "\"c1\"", record("The lighthouse is dark", public = true, knownBy = "\"c1\"")),
        reading("night", "\"c1\",\"c2\"", record("Mara poisoned the wine", about = "\"c2\"")),
        reading("night", "", record("You have the brass key", about = "\"you\"")),
        reading(
            "dawn",
            "\"c2\"",
            record("Mara has the brass key", about = "\"c2\"", knownBy = "\"c2\"", replaces = "f3"),
        ),
    )

    private val scenario = tinyScenario()
    private val generator = ScriptedReadings(readings)
    private val model = ModelChoice(aiModel("deepseek/deepseek-v4.1-flash"), Tuning.Untouched)
    private val source = AppReaderKnowledge(generator, model, Counting())

    private fun Ledger.about(text: String): LedgerEntry = entries.single { it.text == text }

    @Test
    fun `each turn is read by the app's reader, and layers see the shared ledger it folds to`() = runTest {
        val tracker = source.open(scenario)

        val opening = tracker.advance(scenario.turns[0])
        assertEquals(setOf(KAEL), opening.present)
        assertEquals("night", opening.time)
        assertTrue(tracker.ledger.about("The lighthouse is dark").public)

        tracker.advance(scenario.turns[1])
        val poison = tracker.ledger.about("Mara poisoned the wine")
        assertFalse(tracker.ledger.knows(KAEL, poison), "nobody else saw the phial")

        tracker.advance(scenario.turns[2])
        val given = tracker.advance(scenario.turns[3])
        assertEquals(setOf(MARA), given.present)
        val old = tracker.ledger.about("You have the brass key")
        val new = tracker.ledger.about("Mara has the brass key")
        assertEquals(new.id, old.replacedBy)
        assertTrue(tracker.ledger.knows(MARA, new))
        assertEquals(3, new.since.index)
        assertEquals("dawn", new.since.label)

        assertTrue(generator.prompts[3].contains("I give Mara the key."), "the reader sees the player's line")
    }

    @Test
    fun `a second replay reuses the reads, and the trace records what each turn changed`() = runTest {
        scenario.turns.forEach {
            source.open(scenario).let { tracker ->
                scenario.turns.forEach { tracker.advance(it) }
            }
        }
        assertEquals(scenario.turns.size, generator.prompts.size, "each turn is read once, however many replays")

        val trace: ScrapeTrace = assertNotNull(source.trace(scenario))
        assertEquals(scenario.turns.map { it.id }, trace.steps.map { it.turn })
        assertTrue(trace.steps.all { it.promptCharacters > 0 && it.error == null })
        val last = trace.steps.last()
        assertEquals(1, last.recorded.size)
        assertEquals(1, last.replaced.size)
        assertEquals(setOf(MARA), last.present)
    }

    @Test
    fun `a turn that cannot be read changes nothing and keeps the scene`() = runTest {
        val short = AppReaderKnowledge(ScriptedReadings(readings.take(1)), model, Counting())
        val tracker = short.open(scenario)
        tracker.advance(scenario.turns[0])

        val unread = tracker.advance(scenario.turns[1])

        assertEquals(setOf(KAEL), unread.present)
        assertEquals(1, tracker.ledger.entries.size)
        assertNotNull(assertNotNull(short.trace(scenario)).steps.last().error)
    }
}
