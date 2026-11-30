package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Story
import dev.opendungeon.tools.continuity.FakeTextGenerator
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.SUBJECT
import dev.opendungeon.tools.continuity.completed
import dev.opendungeon.tools.continuity.model.ModelChoice
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StallRunTest {

    private val cell = requireNotNull(StallScene.bundled("cell")).copy(rounds = 3)

    /** The narrator writes the same looming hand every beat. */
    private val generator = FakeTextGenerator {
        listOf(TextEvent.Delta("His hand comes closer. It stops."), completed())
    }

    /** The app's reader never manages a read here: play goes on without it, and so does the rollout. */
    private val reader = object : StructuredGenerator {
        override suspend fun <T> generate(request: StructuredRequest<T>): Outcome<T, GenerationError> =
            Outcome.Failure(GenerationError.Refused)
    }

    private val ids = object : IdGenerator {
        private val next = AtomicInteger()

        override fun next(): String = "id-${next.incrementAndGet()}"
    }

    /** Types "I can't move." every turn, and remembers what it read each time. */
    private val player = object : SimulatedPlayer {
        val seen = CopyOnWriteArrayList<Story>()

        override suspend fun next(story: Story, how: String, model: ModelChoice): Outcome<PlayerTurn, GenerationError> {
            seen += story
            return Outcome.Success(PlayerTurn(StallScene.Mode.Do, "I can't move."))
        }
    }

    /** Judges the first beat advanced and every later one held, quoting the hand. */
    private val judge = object : StallJudge {
        val read = CopyOnWriteArrayList<String>()

        override suspend fun judge(story: String, beats: List<Int>, model: ModelChoice): StallJudgement {
            read += story
            return StallJudgement.Judged(
                beats.map { number ->
                    if (number == 1) {
                        BeatJudgement(
                            beat = number,
                            pressure = "the prisoner",
                            verdict = Momentum.Advanced,
                            changed = "the door is down",
                            stalling = emptyList(),
                            overriding = emptyList(),
                            landedOnYou = true,
                        )
                    } else {
                        BeatJudgement(
                            beat = number,
                            pressure = "his hand",
                            verdict = Momentum.Held,
                            changed = "",
                            stalling = listOf("His hand comes closer"),
                            overriding = listOf("It stops"),
                            landedOnYou = false,
                        )
                    }
                },
            )
        }
    }

    private val plan = StallPlan(
        scenes = listOf(cell),
        voicings = listOf(Voicing.Narrator),
        subject = SUBJECT,
        player = SUBJECT,
        judge = JUDGE,
        samples = 2,
        concurrency = 2,
    )

    private suspend fun rollouts() = DefaultStallRun(generator, reader, ids, player, judge).run(plan)

    @Test
    fun `each round the player answers and the app writes the next beat on the story so far`() = runTest {
        val rollouts = rollouts()

        assertEquals(2, rollouts.size)
        rollouts.forEach { rollout ->
            assertNull(rollout.failure)
            val kinds = rollout.entries.map { it.kind }
            val played = List(3) { listOf(EntryKind.Turn, EntryKind.Beat) }.flatten()
            val seeded = cell.seed.map { if (it.kind == StallScene.SeedKind.Turn) EntryKind.Turn else EntryKind.Seed }
            assertEquals(seeded + played, kinds)
            assertEquals(listOf(1, 2, 3), rollout.written.map { it.number })
            assertTrue(rollout.written.all { it.calls.isNotEmpty() })
            assertEquals(cell.seed.count { it.kind != StallScene.SeedKind.Turn } + 3, rollout.readFailures)
        }
        // The player read every beat written before its turn, and the last one it read ends on a written beat.
        val last = player.seen.maxBy { it.beats.size }
        assertEquals(cell.seed.size + 4, last.beats.size)
        assertEquals(Beat.Kind.Narration, last.beats.last().kind)
    }

    @Test
    fun `the judge reads the seed and turns as context and each written beat under its number`() = runTest {
        rollouts()

        val story = judge.read.first()
        assertContains(story, "[Story, before play]")
        assertContains(story, "[The player's turn: what you do]\nI can't move.")
        assertContains(story, "[Beat 3]\nHis hand comes closer. It stops.")
    }

    @Test
    fun `verdicts land on their beats, quotes are marked, and a run of held beats is the longest stall`() = runTest {
        val rollout = rollouts().first()

        assertEquals(listOf(Momentum.Advanced, Momentum.Held, Momentum.Held), rollout.written.map { it.verdict })
        assertEquals(2, rollout.longestStall)
        val held = rollout.written.last().parts.single()
        assertTrue(held.stalling)
        assertTrue(held.overriding)
        assertFalse(rollout.written.first().parts.single().stalling)
    }

    @Test
    fun `the report shows each turn and beat with its verdict and marks`() = runTest {
        val rollouts = rollouts()
        val page = StallReport.render(listOf(cell), StallReport.Header("subject", "player", "judge", "now"), rollouts)

        assertContains(page, "| `cell` | narrator | 2 | 6 | 2 (33%) | 4 (66%) | 0 (0%) | 2.0 / 2 | 2 (33%) | 4 | 0 |")
        assertContains(page, "**You** (do): I can't move.")
        assertContains(page, "#### Beat 1 · advanced · landed on you")
        assertContains(page, "Pressure: the prisoner")
        assertContains(page, "#### Beat 2 · ⚠ held · ⛔ decided for you")
        assertContains(page, "- ⚠ ⛔ _narration_: His hand comes closer. It stops.")
        assertContains(page, "- ⚠ stalls: \"His hand comes closer\"")
    }

    @Test
    fun `a player that fails ends the rollout there and says so, keeping what was played`() = runTest {
        val failing = object : SimulatedPlayer {
            override suspend fun next(story: Story, how: String, model: ModelChoice) =
                Outcome.Failure(GenerationError.Refused)
        }

        val rollout = DefaultStallRun(generator, reader, ids, failing, judge).run(plan).first()

        assertContains(rollout.failure.orEmpty(), "simulated player failed in round 1")
        assertTrue(rollout.written.isEmpty())
        assertEquals(cell.seed.size, rollout.entries.size)
    }
}
