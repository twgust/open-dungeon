package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.tools.continuity.ledger.KnowledgeSource
import dev.opendungeon.tools.continuity.ledger.KnowledgeTracker
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.CastMember
import dev.opendungeon.tools.continuity.scenario.Passage
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Knowledge a model scrapes from the story as it is played, one call per turn, the way the game will have
 * to: the scraper reads only the new turn as the player and narrator wrote it, the last turn's scene, and at
 * most [slice] of the ledger's facts, so its prompt stays the same size however long the story runs.
 *
 * Every policy on this source reads the same scrape. The first replay of a story calls the scraper; later
 * ones reuse its steps, so policies differ only in how they show what was scraped, and the scrape is paid
 * for once.
 */
internal class ScrapedKnowledge(
    private val scraper: TurnScraper,
    private val model: ModelChoice,
    private val slice: Int = DEFAULT_SLICE,
) : KnowledgeSource {

    init {
        require(slice >= 1) { "Show the scraper at least one fact, not $slice" }
    }

    override val suffix: String = "@scrape"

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
        val raw =
            ScriptedTurn(
                id = turn.id,
                player = turn.player,
                narration = listOf(Passage(turn.narrationText)),
                interlude = turn.interlude,
            )
        val scene = last?.let { ScrapePrompts.Scene(it.perceived.time, it.perceived.present) }
        val shown = sliceFor(before, raw, scenario, scene?.present.orEmpty())
        val messages = ScrapePrompts.messages(
            scenario,
            ScrapePrompts.RawTurn(index + 1, raw.player, raw.narrationText),
            scene,
            before,
            shown,
        )
        val step = ScrapeStep(
            turn = turn.id,
            index = index,
            promptCharacters = messages.sumOf { it.text.length },
            shown = shown.size,
            held = before.current.size,
        )
        return when (val reading = scraper.read(messages, model)) {
            is Outcome.Failure -> {
                // A turn the scraper could not read changes nothing; the scene carries on as it was.
                val carried = raw.copy(present = scene?.present.orEmpty(), time = scene?.time)
                Scraped(
                    before,
                    carried,
                    step.copy(time = scene?.time, present = carried.present, error = reading.error.toString()),
                )
            }
            is Outcome.Success -> {
                val applied = ReadingApplier(scenario.cast.mapTo(HashSet()) { it.id }, scenario.protagonist.id)
                    .apply(before, raw, index, reading.value, scene?.time, step)
                Scraped(applied.ledger, applied.perceived, applied.step)
            }
        }
    }

    /**
     * The facts that still hold which bear most on [turn]: those about, or known to, the people it names or
     * the last scene held, the newest first among equals. Shown in the order they were written.
     */
    private fun sliceFor(
        ledger: Ledger,
        turn: ScriptedTurn,
        scenario: Scenario,
        lastPresent: Set<CastId>,
    ): List<LedgerEntry> {
        val handles = Handles(scenario)
        val text = turn.player.orEmpty() + " " + turn.narrationText
        val involved = scenario.cast.filter { it.id in lastPresent || handles.mentions(text, it) }

        fun bearing(entry: LedgerEntry): Int = involved.count { member ->
            member.id in entry.knownBy || entry.toldTo.any { it.who == member.id } ||
                handles.mentions(entry.text, member)
        }
        // The ledger lists entries in the order they were written, so a later position is a newer fact.
        return ledger.current.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<LedgerEntry>> {
                    bearing(it.value)
                }.thenByDescending { it.index },
            )
            .take(slice)
            .sortedBy { it.index }
            .map { it.value }
    }

    private data class Scraped(val ledger: Ledger, val perceived: ScriptedTurn, val step: ScrapeStep)

    companion object {
        /** Enough for a scene's worth of facts, small enough that the prompt stays a couple of thousand tokens. */
        const val DEFAULT_SLICE: Int = 40
    }
}

/**
 * The words a text names a cast member by: their id ("mom") and each part of their name, less the parts they
 * share with the protagonist, such as a family name. Matched as whole words, ignoring case.
 */
private class Handles(scenario: Scenario) {
    private val shared = words(scenario.protagonist.name)
    private val patterns = scenario.cast.associate { member ->
        val handles = (words(member.name) - shared) + member.id.value.lowercase()
        member.id to
            Regex(
                handles.joinToString(separator = "|", prefix = "\\b(", postfix = ")\\b") {
                    Regex.escape(it)
                },
                RegexOption.IGNORE_CASE,
            )
    }

    fun mentions(text: String, member: CastMember): Boolean = patterns.getValue(member.id).containsMatchIn(text)

    private fun words(name: String): Set<String> =
        name.lowercase().split(Regex("""[^\p{L}]+""")).filter { it.length >= MIN_HANDLE }.toSet()

    private companion object {
        const val MIN_HANDLE = 3
    }
}
