package dev.opendungeon.tools.continuity.app

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.continuity.DefaultReadBeat
import dev.opendungeon.domain.continuity.ReadBeat
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Story
import dev.opendungeon.tools.continuity.ledger.EntryId
import dev.opendungeon.tools.continuity.ledger.KnowledgeTracker
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Passage
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn
import dev.opendungeon.tools.continuity.scrape.Replacement
import dev.opendungeon.tools.continuity.scrape.ScrapeStep
import dev.opendungeon.tools.continuity.scrape.ScrapeTrace
import dev.opendungeon.tools.continuity.scrape.Told
import dev.opendungeon.tools.continuity.scrape.TracedKnowledge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Knowledge as the app keeps it while a story is played: each turn becomes the story's beats, the app's own
 * [ReadBeat] reads the narration into ledger ops, and the shared ledger folds the log, exactly as play does.
 * Knowledge layers then read that ledger through [SharedLedgerView], so a run on this source measures the
 * shipped reader and fold rather than a harness copy of them.
 *
 * Like [dev.opendungeon.tools.continuity.scrape.ScrapedKnowledge], the first replay of a story pays for the
 * reads and later replays reuse them. The app reads no thoughts out of the player's line, so the turn it hands
 * back has none: a `perceived/` policy on this source hears the line as typed.
 */
internal class AppReaderKnowledge(generator: StructuredGenerator, model: ModelChoice, ids: IdGenerator) :
    TracedKnowledge {

    override val suffix: String = SUFFIX

    private val measured = MeasuredGenerator(generator)
    private val readBeat: ReadBeat = DefaultReadBeat(measured, ids)
    private val drafting = DraftingModel(model.model, model.tuning)

    private val lock = Mutex()
    private val reads = mutableMapOf<String, MutableList<Read>>()

    override suspend fun trace(scenario: Scenario): ScrapeTrace? = lock.withLock {
        reads[scenario.id]?.takeIf { it.isNotEmpty() }?.let { done ->
            ScrapeTrace(done.map { it.step }, done.last().view)
        }
    }

    override fun open(scenario: Scenario): KnowledgeTracker = Tracker(StoryScript(scenario))

    private inner class Tracker(private val script: StoryScript) : KnowledgeTracker {
        private var index = 0

        override var ledger: Ledger = Ledger.Empty
            private set

        override suspend fun advance(turn: ScriptedTurn): ScriptedTurn {
            val read = lock.withLock {
                val done = reads.getOrPut(script.scenario.id) { mutableListOf() }
                done.getOrNull(index)?.also { check(it.step.turn == turn.id) { "Replays must play the same turns" } }
                    ?: read(script, turn, index, done.lastOrNull()?.log.orEmpty()).also { done += it }
            }
            index++
            ledger = read.view
            return read.perceived
        }
    }

    private suspend fun read(script: StoryScript, turn: ScriptedTurn, index: Int, log: List<LedgerOp>): Read {
        val story = script.through(index)
        val before = DefaultStoryLedgers.fold(story, log)
        val beat = script.narrationOf(turn.id)
        val (answer, sent) = measured.measuring { readBeat(story, before, beat, drafting) }
        val base = ScrapeStep(
            turn = turn.id,
            index = index,
            promptCharacters = sent,
            // The app's reader picks its own slice of the ledger; this is how many facts it could pick from.
            shown = before.entries.count { it.until == null },
            held = before.entries.count { it.until == null },
        )
        return when (answer) {
            is Outcome.Failure -> {
                // A beat that could not be read changes nothing, as in play; the scene stays as it was.
                val present = SharedLedgerView.presentAt(script, before, index - 1)
                val view = SharedLedgerView.of(script, before)
                Read(log, view, raw(turn, present, turn.time), base.copy(present = present, error = "${answer.error}"))
            }
            is Outcome.Success -> {
                val ops = answer.value
                val after = log + ops
                val view = SharedLedgerView.of(script, DefaultStoryLedgers.fold(story, after))
                val scene = ops.filterIsInstance<LedgerOp.Scene>().firstOrNull()
                val present = scene?.present.orEmpty().mapTo(LinkedHashSet()) { CastId(it.value) }
                val time = scene?.time?.label ?: turn.time
                Read(after, view, raw(turn, present, time), base.recording(ops, present, time))
            }
        }
    }

    /** The turn as the app perceived it: the line as typed, the narration as one passage, who was there. */
    private fun raw(turn: ScriptedTurn, present: Set<CastId>, time: String?): ScriptedTurn = ScriptedTurn(
        id = turn.id,
        player = turn.player,
        narration = listOf(Passage(turn.narrationText)),
        present = present,
        time = time,
        interlude = turn.interlude,
    )

    private fun ScrapeStep.recording(ops: List<LedgerOp>, present: Set<CastId>, time: String?): ScrapeStep {
        val established = ops.filterIsInstance<LedgerOp.Establish>().map { it.fact }
        val tellings = ops.filterIsInstance<LedgerOp.Perceive>().map { it.perception }.filter { it.how is How.Told }
        return copy(
            time = time,
            present = present,
            recorded = established.map { EntryId(it.id.value) },
            replaced = established.mapNotNull { fact ->
                fact.replaces?.let { Replacement(EntryId(it.value), EntryId(fact.id.value)) }
            },
            told = tellings.groupBy { it.fact }.map { (fact, told) ->
                Told(EntryId(fact.value), told.mapTo(LinkedHashSet()) { CastId(it.who.value) })
            },
        )
    }

    /** One turn read: the log after it, the ledger as layers read it, the turn as perceived, and its record. */
    private class Read(val log: List<LedgerOp>, val view: Ledger, val perceived: ScriptedTurn, val step: ScrapeStep)

    companion object {
        const val SUFFIX: String = "@app"
    }
}

/**
 * A [StructuredGenerator] that adds up the characters of the messages it sends while [measuring], so the app's
 * reader, which builds its own prompt, can be held to the same bound as the harness's readers.
 */
internal class MeasuredGenerator(private val inner: StructuredGenerator) : StructuredGenerator {
    private var sent = 0

    override suspend fun <T> generate(request: StructuredRequest<T>): Outcome<T, GenerationError> {
        sent += request.messages.sumOf { it.text.length }
        return inner.generate(request)
    }

    /** Runs [block], and returns what it answered with the characters it sent. Callers take turns. */
    suspend fun <R> measuring(block: suspend () -> R): Pair<R, Int> {
        sent = 0
        val result = block()
        return result to sent
    }
}
