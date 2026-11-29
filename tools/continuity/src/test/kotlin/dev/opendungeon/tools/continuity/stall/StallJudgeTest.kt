package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.tools.continuity.FakeStructuredGenerator
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.judge.JudgeFailure
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs

class StallJudgeTest {

    private fun beat(number: Int, verdict: Momentum, stalling: List<String> = emptyList()) =
        BeatJudgement(
            number,
            pressure = "the prisoner",
            verdict = verdict,
            changed = "",
            stalling = stalling,
            overriding = listOf(" "),
            landedOnYou = false,
        )

    @Test
    fun `a judge that leaves a beat out is told which it judged and asked once more`() = runTest {
        val generator = FakeStructuredGenerator(
            Outcome.Success(JudgedBeats(listOf(beat(1, Momentum.Held)))),
            Outcome.Success(
                JudgedBeats(listOf(beat(2, Momentum.BackedOff, listOf("he lowers his hand")), beat(1, Momentum.Held))),
            ),
        )

        val judged = ModelStallJudge(generator).judge("[Beat 1]\n…\n\n[Beat 2]\n…", listOf(1, 2), JUDGE)

        val beats = assertIs<StallJudgement.Judged>(judged).beats
        assertEquals(listOf(1, 2), beats.map { it.beat })
        assertEquals(listOf(Momentum.Held, Momentum.BackedOff), beats.map { it.verdict })
        assertEquals(emptyList(), beats.first().overriding)
        val retry = generator.requests.last().messages
        assertIs<ChatMessage.Assistant>(retry[retry.size - 2])
        assertContains(retry.last().text, "You judged beats 1. Judge each of beats 1, 2 exactly once.")
    }

    @Test
    fun `a judge that misses again fails, saying what it judged`() = runTest {
        val once = JudgedBeats(listOf(beat(1, Momentum.Advanced)))
        val generator = FakeStructuredGenerator(Outcome.Success(once), Outcome.Success(once))

        val judged = ModelStallJudge(generator).judge("…", listOf(1, 2), JUDGE)

        val reason = assertIs<StallJudgement.Failed>(judged).reason
        assertEquals(JudgeFailure.Incomplete("Judged beats 1"), reason)
    }

    @Test
    fun `verdicts are written as the schema names them`() {
        val wire = Json.encodeToString(BeatJudgement.serializer(), beat(1, Momentum.BackedOff))
        assertContains(wire, "\"backed_off\"")
        assertIs<JsonObject>(Json.parseToJsonElement(wire))
    }
}
