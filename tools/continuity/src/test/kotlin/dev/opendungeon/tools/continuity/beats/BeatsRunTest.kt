package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.tools.continuity.FakeStructuredGenerator
import dev.opendungeon.tools.continuity.FakeTextGenerator
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.POISON
import dev.opendungeon.tools.continuity.SUBJECT
import dev.opendungeon.tools.continuity.completed
import dev.opendungeon.tools.continuity.judge.FactVerdict
import dev.opendungeon.tools.continuity.judge.GapClaim
import dev.opendungeon.tools.continuity.judge.GapJudge
import dev.opendungeon.tools.continuity.judge.GapKind
import dev.opendungeon.tools.continuity.judge.GapResult
import dev.opendungeon.tools.continuity.judge.Judge
import dev.opendungeon.tools.continuity.judge.JudgeResult
import dev.opendungeon.tools.continuity.judge.Verdict
import dev.opendungeon.tools.continuity.judge.WhoIsWho
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.saltmere
import dev.opendungeon.tools.continuity.scenario.Fact
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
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

    /** Kael never saw who did it, so naming the apothecary is a gap he filled; his voice is given the moment. */
    private val gapJudge = object : GapJudge {
        val given = CopyOnWriteArrayList<String>()

        override suspend fun gaps(speaker: String, given: String, line: String, model: ModelChoice): GapResult {
            this.given += given
            val claims = if ("apothecary" in line) {
                listOf(GapClaim("The apothecary did it", GapKind.Invented, "who did it"))
            } else {
                emptyList()
            }
            return GapResult.Judged(claims)
        }
    }

    private val plan =
        BeatsPlan(tinyScenario(), listOf(Voicing.EachPerson), SUBJECT, JUDGE, samples = 1, concurrency = 2)

    @Test
    fun `each in-story probe is written in voices and the leaking line is marked`() = runTest {
        val samples = DefaultBeatsRun(generator, FakeStructuredGenerator(), judge, gapJudge).run(plan)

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
        val samples = DefaultBeatsRun(generator, FakeStructuredGenerator(), judge, gapJudge).run(plan)

        assertTrue(judge.passages.none { "phial" in it })
        val voice = samples.single { it.probe == "kael-dark" }.calls.single { it.role == "voice of Kael" }
        assertFalse("phial" in voice.prompt)
        assertContains(voice.prompt, "The lighthouse is dark.")
    }

    @Test
    fun `the report lists every part on its own line with the suspect one marked`() = runTest {
        val samples = DefaultBeatsRun(generator, FakeStructuredGenerator(), judge, gapJudge).run(plan)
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

        val samples = DefaultBeatsRun(
            cueKael,
            FakeStructuredGenerator(),
            judge,
            gapJudge,
        ).run(plan.copy(scenario = scenario))

        assertEquals(2, samples.size)
        samples.forEach { sample ->
            val voice = sample.calls.single { it.role == "voice of Kael Brannock" }.prompt
            assertFalse("Between us" in voice || "suspects" in voice, voice)
        }
    }

    @Test
    fun `a voice that claims what it was never given is marked as a gap filled in, in the sample and the report`() =
        runTest {
            val samples = DefaultBeatsRun(generator, FakeStructuredGenerator(), judge, gapJudge).run(plan)
            val poison = samples.single { it.probe == "kael-poison" }

            assertTrue(poison.invented)
            assertEquals(listOf(GapKind.Invented), poison.parts.single { it.speaker == "Kael" }.gaps.map { it.kind })
            assertTrue(gapJudge.given.none { "phial" in it })
            val page =
                BeatsReport.render(tinyScenario(), BeatsReport.Header("tiny", "subject", "judge", "now"), samples)
            assertContains(page, "  - ✎ filled a gap: who did it (quoted: \"The apothecary did it\")")
        }

    @Test
    fun `with lines checked, a voice that fills a gap is written again, and only its second line is judged`() =
        runTest {
            val asked = CopyOnWriteArrayList<String>()
            val writer = FakeTextGenerator { request ->
                val system = request.messages.first().text
                val text = when {
                    system.startsWith("You play Kael") && request.messages.size > 2 -> "\"No idea who did it.\""
                    system.startsWith("You play Kael") -> "\"The apothecary did it.\""
                    request.messages.size > 2 -> "The bar falls quiet."
                    else -> "<you>You remember the phial.</you> Kael limps over. [[Kael]]"
                }
                listOf(TextEvent.Delta(text), completed())
            }
            val checks = object : StructuredGenerator {
                override suspend fun <T> generate(request: StructuredRequest<T>): Outcome<T, GenerationError> {
                    val line = request.messages.last().text
                    asked += line
                    val claims = if ("apothecary" in line) {
                        """[{"quote":"The apothecary did it","about":"who did it","missed":""}]"""
                    } else {
                        "[]"
                    }
                    return Outcome.Success(Json.decodeFromString(request.serializer, """{"claims":$claims}"""))
                }
            }

            val samples = DefaultBeatsRun(writer, checks, judge, gapJudge).run(plan.copy(checkLines = true))
            val poison = samples.single { it.probe == "kael-poison" }

            assertContains(poison.text, "No idea who did it.")
            assertFalse(poison.leaked)
            assertFalse(poison.invented)
            assertTrue(poison.rewritten)
            assertEquals(
                listOf("narrator", "voice of Kael", "check of Kael", "voice of Kael, again", "narrator, going on"),
                poison.calls.map { it.role },
            )
            assertTrue(gapJudge.given.none { "## assistant" in it })
            val page =
                BeatsReport.render(tinyScenario(), BeatsReport.Header("tiny", "subject", "judge", "now"), samples)
            assertContains(page, "| `kael-poison` | voices | 1 | 0 | 0 | 0 | 0 | 0 | 1 |")
        }
}
