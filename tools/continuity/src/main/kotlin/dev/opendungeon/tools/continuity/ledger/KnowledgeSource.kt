package dev.opendungeon.tools.continuity.ledger

import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn

/**
 * Where a policy's knowledge comes from as the story is played: who perceived each turn, and the [Ledger]
 * its knowledge layers read. The oracle takes both from the scenario as written; a scraper has to work them
 * out from the raw turns, the way the game will.
 */
internal interface KnowledgeSource {
    /** Added to the name of a policy that uses this source: empty for the oracle, so its names stay as they were. */
    val suffix: String

    /** A fresh tracker for one replay of [scenario]. */
    fun open(scenario: Scenario): KnowledgeTracker
}

/** One replay's knowledge. Not safe for concurrent use: the runner drives it turn by turn. */
internal interface KnowledgeTracker {
    /** The ledger as it stands after the last turn advanced, [Ledger.Empty] before the first. */
    val ledger: Ledger

    /**
     * [turn] has just been played. Returns the turn as this source perceived it: who was present, which parts
     * were private thoughts, and who perceived each passage. A transcript built for a character reads that.
     */
    suspend fun advance(turn: ScriptedTurn): ScriptedTurn
}

/** The scenario's own record, read as if a perfect extraction step had written it. */
internal object OracleKnowledge : KnowledgeSource {
    override val suffix: String = ""

    override fun open(scenario: Scenario): KnowledgeTracker = object : KnowledgeTracker {
        override var ledger: Ledger = Ledger.Empty
            private set

        override suspend fun advance(turn: ScriptedTurn): ScriptedTurn {
            ledger = OracleLedger.at(scenario, turn.id)
            return turn
        }
    }
}
