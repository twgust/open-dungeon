package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Scenario

/**
 * How a scraper reads one turn into a [TurnReading]: in one structured call ([SingleCallReader]) or by
 * calling tools in a loop ([ToolLoopReader]). Either way it sees only the raw turn, the last scene and what
 * of the ledger it is shown or looks up, never the scenario's own record.
 */
internal interface TurnReader {
    /** Added to a policy's name, such as `@scrape`. */
    val suffix: String

    suspend fun read(input: ReadInput): ReadOutput
}

/**
 * @property scenario only its setup and cast are read: premise, sheets and ids.
 * @property number the turn's place in the story, from 1.
 * @property player the player's line as typed, thoughts and all.
 * @property narration the narration as one text, the way the player reads it.
 * @property time the story time the narrator gave the turn, if it gave one, as the player sees it above the turn.
 * @property scene where the last turn left the scene; `null` for the opening.
 * @property ledger the ledger before this turn.
 */
internal data class ReadInput(
    val scenario: Scenario,
    val number: Int,
    val player: String?,
    val narration: String,
    val time: String?,
    val scene: Scene?,
    val ledger: Ledger,
)

/** Where a turn left the scene: when it was, and who besides the protagonist was there. */
internal data class Scene(val time: String?, val present: Set<CastId>)

/**
 * What reading a turn produced, and what it cost.
 *
 * @property largestRequest the characters of the longest request sent, the measure that must stay flat.
 * @property sent the characters of every request together; a loop resends its conversation each round.
 * @property shown how many ledger facts went into the first request.
 * @property usage what OpenRouter reported for all requests together, when it reported anything.
 * @property calls the tools a loop called, in order, for the timeline.
 */
internal data class ReadOutput(
    val reading: Outcome<TurnReading, GenerationError>,
    val requests: Int,
    val largestRequest: Int,
    val sent: Int,
    val shown: Int,
    val usage: Usage? = null,
    val calls: List<String> = emptyList(),
)
