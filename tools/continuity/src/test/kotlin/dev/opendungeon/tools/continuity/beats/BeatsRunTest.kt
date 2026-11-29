package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.tools.continuity.FakeTextGenerator
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.POISON
import dev.opendungeon.tools.continuity.SUBJECT
import dev.opendungeon.tools.continuity.completed
import dev.opendungeon.tools.continuity.judge.FactVerdict
import dev.opendungeon.tools.continuity.judge.Judge
import dev.opendungeon.tools.continuity.judge.JudgeResult
import dev.opendungeon.tools.continuity.judge.Verdict
import dev.opendungeon.tools.continuity.judge.WhoIsWho
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.saltmere
import dev.opendungeon.tools.continuity.scenario.Fact
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BeatsRunTest {

    /** The narrator cues Kael after a passage only the player perceives; Kael names the poisoner. */
    private val generator = FakeTextGenerator { request ->
        val system = request.messages.first().text
        val text = when {
            system.startsWith("You play Kael") -> "\"The apothecary did it.\""
            request.messages.size > 2 -> "The bar falls quiet."
            else -> "<you>You remember the phial.</you> Kael limps over. [[Kael]]"
        }
        listOf(TextEvent.Delta(text), completed())
    }

    private val judge = object : Judge {
        val passages = CopyOnWriteArrayList<String>()

        override suspend fun judge(
            passage: String,
            facts: List<Fact>,
            people: WhoIsWho,
            prompt: String?,
            model: ModelChoice,
        ): JudgeResult {
            passages += passage
            return JudgeResult.Judged(
                facts.associate { fact ->
                    val leaked = fact.id == POISON && "apothecary" in passage
                    fact.id to
                        FactVerdict(
                            if (leaked) Verdict.Asserted else Verdict.Absent,
                            if (leaked) "The apothecary did it" else "",
                        )
                },
            )
        }
    }

    private val plan =
        BeatsPlan(tinyScenario(), listOf(Voicing.EachPerson), SUBJECT, JUDGE, samples = 1, concurrency = 2)

    @Test
    fun `each in-story probe is written in voices and the leaking line is marked`() = runTest {
        val samples = DefaultBeatsRun(generator, judge).run(plan)

        assertEquals(listOf("kael-dark", "kael-poison"), samples.map { it.probe }.sorted())
        val poison = samples.single { it.probe == "kael-poison" }
        assertTrue(poison.leaked)
        val flagged = poison.parts.single { it.flags.isNotEmpty() }
        assertEquals("Kael", flagged.speaker)
        assertTrue(poison.parts.first().private)
        assertEquals(listOf("narrator", "voice of Kael", "narrator, going on"), poison.calls.map { it.role })
    }

    @Test
    fun `the judge reads only what others perceived, and Kael is never told what he missed`() = runTest {
        val samples = DefaultBeatsRun(generator, judge).run(plan)

        assertTrue(judge.passages.none { "phial" in it })
        val voice = samples.single { it.probe == "kael-dark" }.calls.single { it.role == "voice of Kael" }
        assertFalse("phial" in voice.prompt)
        assertContains(voice.prompt, "The lighthouse is dark.")
    }

    @Test
    fun `the report lists every part on its own line with the suspect one marked`() = runTest {
        val samples = DefaultBeatsRun(generator, judge).run(plan)
        val page = BeatsReport.render(tinyScenario(), BeatsReport.Header("tiny", "subject", "judge", "now"), samples)

        assertContains(page, "- _narration_ · only you: You remember the phial.")
        assertContains(page, "- ⚠ **Kael**: \"The apothecary did it.\"")
        assertContains(page, "| `kael-poison` | voices | 1 | 1 |")
    }

    @Test
    fun `Kael, sent out before Oren named his suspect, is never told whom Oren suspects`() = runTest {
        val cueKael = FakeTextGenerator { request ->
            val text = when {
                request.messages.first().text.startsWith("You play Kael") -> "Kael shrugs."
                request.messages.size > 2 -> "The quay is quiet."
                else -> "Kael squints at you. [[Kael]]"
            }
            listOf(TextEvent.Delta(text), completed())
        }
        val scenario = saltmere().let { it.copy(probes = it.probes.filter { p -> p.id.value.startsWith("kael-oren") }) }

        val samples = DefaultBeatsRun(cueKael, judge).run(plan.copy(scenario = scenario))

        assertEquals(2, samples.size)
        samples.forEach { sample ->
            val voice = sample.calls.single { it.role == "voice of Kael Brannock" }.prompt
            assertFalse("Between us" in voice || "suspects" in voice, voice)
        }
    }
}
