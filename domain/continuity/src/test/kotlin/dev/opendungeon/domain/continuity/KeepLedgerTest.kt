package dev.opendungeon.domain.continuity

import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class KeepLedgerTest {

    private val stories = InMemoryStories(linden)
    private val ledgers = InMemoryLedgers()
    private val reads = ScriptedReads()
    private val drafter = FakeDrafter()
    private val keep = DefaultKeepLedger(stories, ledgers, reads, drafter)

    private val dawn = BeatId("dawn")
    private val noon = BeatId("noon")

    /** Runs [test] while the ledger is kept, as play keeps it while the story is open, from after [first]. */
    private fun following(first: () -> Unit = {}, test: suspend TestScope.() -> Unit) = runTest {
        first()
        val keeping = launch { keep(linden.id) }
        advanceUntilIdle()
        try {
            test()
        } finally {
            keeping.cancel()
        }
    }

    private suspend fun TestScope.play(story: Story) {
        stories.save(story)
        advanceUntilIdle()
    }

    private fun readBeats(): List<BeatId> = ledgers.stored(linden.id).filterIsInstance<LedgerOp.Scene>().map { it.beat }

    @Test
    fun `every beat a model wrote is read once, oldest first, each against the ledger before it`() = following {
        assertEquals(listOf(dawn, noon), reads.reads.map { it.first })
        assertEquals(listOf(dawn, noon), readBeats())
        assertEquals(listOf(null, "dawn"), reads.ledgers.map { it.now.time?.label })

        play(linden.copy(guide = "Make Helga nosy.", title = "Linden"))
        assertEquals(2, reads.reads.size, "nothing is read again while the beats stay as they were")
    }

    @Test
    fun `a beat written again, or the turn before it, is read again, and nothing else is`() = following {
        val retried = linden.copy(beats = linden.beats.dropLast(1) + Beat(noon, Beat.Kind.Narration, "Saga laughs."))
        play(retried)
        val edited = retried.copy(
            beats = retried.beats.map { if (it.kind == Beat.Kind.Turn) it.copy(text = "I wait.") else it },
        )
        play(edited)

        assertEquals(listOf(dawn, noon, noon, noon), reads.reads.map { it.first })
        assertEquals(listOf(dawn, noon), readBeats(), "a beat read again keeps one reading")
    }

    @Test
    fun `what was read of a beat taken back is dropped, and the player's own ops stay`() = following {
        val mine = LedgerOp.Retract(OpId("mine"), Source.Player, FactId("x"))
        ledgers.append(linden.id, listOf(mine))

        play(linden.copy(beats = linden.beats.take(1)))

        assertEquals(listOf(dawn), readBeats())
        assertEquals(listOf<LedgerOp>(mine), ledgers.stored(linden.id).filter { it.source == Source.Player })
        assertEquals("forget linden: noon", ledgers.writes.last())
    }

    @Test
    fun `reading waits for a model, and a failed read leaves it and every later beat unread`() = following(
        first = {
            drafter.model.value = null
            reads.failing = setOf(dawn)
        },
    ) {
        assertEquals(emptyList(), reads.reads)

        drafter.model.value = reader
        advanceUntilIdle()
        assertEquals(listOf(dawn), reads.reads.map { it.first }, "noon waits behind dawn")
        assertEquals(emptyList(), readBeats())

        reads.failing = emptySet()
        play(linden.copy(beats = linden.beats + Beat(BeatId("t2"), Beat.Kind.Turn, "I hug her.")))
        assertEquals(listOf(dawn, noon), readBeats(), "the next change of beats tries again")
    }

    @Test
    fun `a newer change of beats cancels a read under way`() = following(first = {
        reads.hold = CompletableDeferred()
    }) {
        val hold = checkNotNull(reads.hold)
        play(linden.copy(beats = linden.beats.take(1)))
        hold.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(dawn), readBeats())
    }
}
