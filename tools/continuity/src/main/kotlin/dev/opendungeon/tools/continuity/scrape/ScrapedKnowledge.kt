package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.tools.continuity.ledger.KnowledgeSource
import dev.opendungeon.tools.continuity.ledger.KnowledgeTracker
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.scenario.Passage
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Knowledge a model scrapes from the story as it is played, turn by turn, the way the game will have to: the
 * [reader] sees only the new turn as the player and narrator wrote it, the last turn's scene, and what of the
 * ledger it is shown or looks up, so its prompt stays bounded however long the story runs.
 *
 * Every policy on this source reads the same scrape. The first replay of a story calls the reader; later ones
 * reuse its steps, so policies differ only in how they show what was scraped, and the scrape is paid for once.
 */
internal class ScrapedKnowledge(private val reader: TurnReader) : KnowledgeSource {

    override val suffix: String = reader.suffix

    private val lock = Mutex()
    private val scrapes = mutableMapOf<String, MutableList<Scraped>>()

    /** The scrape of [scenario] so far, or `null` when no policy has replayed it. */
    suspend fun trace(scenario: Scenario): ScrapeTrace? = lock.withLock {
        scrapes[scenario.id]?.takeIf { it.isNotEmpty() }?.let { done ->
            ScrapeTrace(done.map { it.step }, done.last().ledger)
        }
    }

    override fun open(scenario: Scenario): KnowledgeTracker = Tracker(scenario)

    private inner class Tracker(private val scenario: Scenario) : KnowledgeTracker {
        private var index = 0

        override var ledger: Ledger = Ledger.Empty
            private set

        override suspend fun advance(turn: ScriptedTurn): ScriptedTurn {
            val scraped = lock.withLock {
                val done = scrapes.getOrPut(scenario.id) { mutableListOf() }
                done.getOrNull(index)?.also { check(it.step.turn == turn.id) { "Replays must play the same turns" } }
                    ?: scrape(scenario, turn, index, done.lastOrNull()).also { done += it }
            }
            index++
            ledger = scraped.ledger
            return scraped.perceived
        }
    }

    private suspend fun scrape(scenario: Scenario, turn: ScriptedTurn, index: Int, last: Scraped?): Scraped {
        val before = last?.ledger ?: Ledger.Empty
        // The turn as the player read it: their line as typed, the narration as one text, and the story time
        // the narrator gave it. Who was there, what was thought and who perceived what are for the scraper.
        val raw = ScriptedTurn(
            id = turn.id,
            player = turn.player,
            narration = listOf(Passage(turn.narrationText)),
            time = turn.time,
            interlude = turn.interlude,
        )
        val scene = last?.let { Scene(it.perceived.time, it.perceived.present) }
        val read = reader.read(ReadInput(scenario, index + 1, raw.player, raw.narrationText, raw.time, scene, before))
        val step = ScrapeStep(
            turn = turn.id,
            index = index,
            promptCharacters = read.largestRequest,
            shown = read.shown,
            held = before.current.size,
            requests = read.requests,
            sentCharacters = read.sent,
            costUsd = read.usage?.cost?.toPlainString(),
            calls = read.calls,
        )
        return when (val reading = read.reading) {
            is Outcome.Failure -> {
                // A turn the scraper could not read changes nothing; the scene carries on as it was.
                val carried = raw.copy(present = scene?.present.orEmpty(), time = raw.time ?: scene?.time)
                val failed = step.copy(time = carried.time, present = carried.present, error = reading.error.toString())
                Scraped(before, carried, failed)
            }
            is Outcome.Success -> {
                val applied = ReadingApplier(scenario.cast.mapTo(HashSet()) { it.id }, scenario.protagonist.id)
                    .apply(before, raw, index, reading.value, raw.time ?: scene?.time, step)
                Scraped(applied.ledger, applied.perceived, applied.step)
            }
        }
    }

    private data class Scraped(val ledger: Ledger, val perceived: ScriptedTurn, val step: ScrapeStep)
}
