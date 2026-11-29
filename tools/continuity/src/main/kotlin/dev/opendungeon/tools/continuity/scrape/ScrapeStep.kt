package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.tools.continuity.ledger.EntryId
import dev.opendungeon.tools.continuity.ledger.KnowledgeSource
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.TurnId
import kotlinx.serialization.Serializable

/**
 * What the scraper did with one turn: what it was shown, what it read, and what it changed. A run's steps
 * in order are the ledger's history, for a person to read how the facts built up.
 *
 * @property promptCharacters the length of the scraper's longest request, which must stay bounded as the story grows.
 * @property requests how many requests reading the turn took: one for a single call, one per round for a loop.
 * @property sentCharacters the characters of every request together.
 * @property costUsd what OpenRouter charged for them, when it said.
 * @property calls the tools a loop called, in order.
 * @property shown how many of the ledger's [held] facts that still held went into the prompt.
 * @property rejected what the scraper answered that could not be applied, such as a thought not copied
 *   from the player's line or an id that names no one.
 * @property error why the scraper gave no answer at all; the turn then changed nothing.
 */
@Serializable
internal data class ScrapeStep(
    val turn: TurnId,
    val index: Int,
    val promptCharacters: Int,
    val shown: Int,
    val held: Int,
    val requests: Int = 1,
    val sentCharacters: Int = promptCharacters,
    val costUsd: String? = null,
    val calls: List<String> = emptyList(),
    val time: String? = null,
    val present: Set<CastId> = emptySet(),
    val thoughts: List<String> = emptyList(),
    val asides: List<SeenAside> = emptyList(),
    val recorded: List<EntryId> = emptyList(),
    val replaced: List<Replacement> = emptyList(),
    val told: List<Told> = emptyList(),
    val rejected: List<String> = emptyList(),
    val error: String? = null,
)

@Serializable
internal data class SeenAside(val text: String, val perceivedBy: Set<CastId>)

@Serializable
internal data class Replacement(val old: EntryId, val new: EntryId)

@Serializable
internal data class Told(val entry: EntryId, val who: Set<CastId>)

/** A source that works its knowledge out as the story is played, and can show how it built up. */
internal interface TracedKnowledge : KnowledgeSource {
    /** The steps of [scenario]'s replay so far, or `null` when no policy has replayed it. */
    suspend fun trace(scenario: Scenario): ScrapeTrace?
}

/** Every step of one scrape of a story, and the ledger it ended with. */
internal data class ScrapeTrace(val steps: List<ScrapeStep>, val ledger: Ledger)
