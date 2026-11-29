package dev.opendungeon.tools.continuity.probe

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.tools.continuity.FakeJudge
import dev.opendungeon.tools.continuity.FakeTextGenerator
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.POISON
import dev.opendungeon.tools.continuity.SUBJECT
import dev.opendungeon.tools.continuity.completed
import dev.opendungeon.tools.continuity.context.PolicySpec
import dev.opendungeon.tools.continuity.context.VoicedPolicy
import dev.opendungeon.tools.continuity.run.DefaultContinuityRun
import dev.opendungeon.tools.continuity.run.DefaultProbeJudge
import dev.opendungeon.tools.continuity.run.RunEvent
import dev.opendungeon.tools.continuity.run.RunPlan
import dev.opendungeon.tools.continuity.run.SampleOutcome
import dev.opendungeon.tools.continuity.scenario.Ask
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.CastMember
import dev.opendungeon.tools.continuity.scenario.Probe
import dev.opendungeon.tools.continuity.scenario.ProbeId
import dev.opendungeon.tools.continuity.scenario.TurnId
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VoicedNarrationTest {

    /** Kael and Mara are both at the table when the player asks who poured the wine. */
    private val scenario = tinyScenario(
        listOf(
            Probe(
                ProbeId("ask-table"),
                after = TurnId("t1"),
                ask = Ask.Action("I ask the table who poured the wine."),
                forbid = setOf(POISON),
            ),
        ),
    )

    private fun plan(policy: String) = RunPlan(
        scenario = scenario,
        policies = listOf(PolicySpec.parse(policy).getOrThrow()),
        subject = SUBJECT,
        judge = JUDGE,
        samples = 1,
        concurrency = 1,
    )

    private fun TextRequest.user(): String = messages.filterIsInstance<ChatMessage.User>().single().text

    private fun TextRequest.system(): String = messages.filterIsInstance<ChatMessage.System>().single().text

    /** The narrator leaves a cue for each of them; each answers with a line naming who they are. */
    private val generator = FakeTextGenerator { request ->
        val system = request.system()
        val text = when {
            "You voice Kael" in system -> "\"Mara did,\" Kael says."
            "You voice Mara" in system -> "\"I did,\" Mara says."
            else ->
                "The room goes quiet.\n\n[[Kael: you ask who poured]]\n\n[[Mara: Kael has answered]]\n\n" +
                    "[[Nobody: anything]] You wait."
        }
        listOf(TextEvent.Delta(text), completed(cost = "0.001"))
    }

    @Test
    fun `a narrator's cues are cut out in order, between its own prose`() {
        assertEquals(
            listOf(
                Cue.Piece.Prose("A. "),
                Cue.Piece.Spoken("Kael", "you ask"),
                Cue.Piece.Prose(" B "),
                Cue.Piece.Spoken("Mara Voss", ""),
            ),
            Cue.split("A. [[ Kael : you ask ]] B [[Mara Voss:]]"),
        )
        assertEquals(listOf(Cue.Piece.Prose("No cues.")), Cue.split("No cues."))
    }

    @Test
    fun `a cue means someone by their name, a part of it, or a longer phrase holding it`() {
        val mara = CastMember(CastId("mara"), "Mara Voss", "An apothecary.")
        assertTrue(mara.answersTo("mara"))
        assertTrue(mara.answersTo("Mara Voss"))
        assertTrue(mara.answersTo("Mara Voss, the apothecary"))
        assertFalse(mara.answersTo("Kael"))
    }

    @Test
    fun `a voiced policy is named for its suffix and reads knowledge as its inner policy does`() {
        val voiced = assertIs<VoicedPolicy>(PolicySpec.parse("perceived/full!voices").getOrThrow())
        assertEquals("perceived/full!voices", voiced.name)
        assertEquals("perceived/full", voiced.inner.name)
        assertEquals("@scrape", PolicySpec.sourceOf("perceived/full+dated@scrape!voices"))
    }

    @Test
    fun `each person speaks from their own context, and the beat comes back whole, its cost summed`() = runTest {
        val result = DefaultContinuityRun(generator, DefaultProbeJudge(FakeJudge()))
            .run(plan("perceived/full!voices")).filterIsInstance<RunEvent.Finished>().single().result

        val kael = generator.requests.single { "You voice Kael" in it.system() }.user()
        assertFalse("You alone see the phial." in kael, "Kael reads only what he perceived")
        assertTrue("you ask who poured" in kael)
        val mara = generator.requests.single { "You voice Mara" in it.system() }.user()
        assertTrue("\"Mara did,\" Kael says." in mara, "each speaker hears those before them")

        val narrator = generator.requests.first().user()
        assertTrue("You alone see the phial." in narrator, "the narrator still reads everything")
        assertTrue("In the scene with you: Kael, Mara." in narrator)

        val judged = assertIs<SampleOutcome.Judged>(result.samples.single().outcome)
        assertEquals(
            "The room goes quiet.\n\n\"Mara did,\" Kael says.\n\n\"I did,\" Mara says.\n\n You wait.",
            judged.answer,
        )
        assertEquals("0.003", judged.usage?.costUsd, "a cue naming nobody in the scene costs nothing")
    }

    @Test
    fun `without voices the beat is one call to the narrator`() = runTest {
        DefaultContinuityRun(generator, DefaultProbeJudge(FakeJudge()))
            .run(plan("perceived/full")).filterIsInstance<RunEvent.Finished>().single()

        assertEquals(1, generator.requests.size)
    }

    @Test
    fun `a voice that fails fails the beat`() = runTest {
        val failing = FakeTextGenerator { request ->
            if ("You voice" in request.system()) {
                listOf(TextEvent.Failed(GenerationError.Refused))
            } else {
                listOf(TextEvent.Delta("[[Kael: you ask]]"), completed())
            }
        }
        val result = DefaultContinuityRun(failing, DefaultProbeJudge(FakeJudge()))
            .run(plan("full!voices")).filterIsInstance<RunEvent.Finished>().single().result

        assertIs<SampleOutcome.Unanswered>(result.samples.single().outcome)
    }
}
