package dev.opendungeon.tools.continuity.scenario

/**
 * Who in the story knows which fact, and since when, as the scenario records it. The protagonist knows
 * every fact; anyone else knows a fact when it is public, when they learned it as it happened, or when
 * they were told it later.
 *
 * This is the ground truth a knowledge ledger has to reproduce. The harness hands it to policies as an
 * oracle, so a layer built on it measures the best a perfect extraction step could do.
 */
internal class Knowledge(private val scenario: Scenario) {

    private val timeline = Timeline(scenario)

    /** Whether [who] knows [fact] by the end of [turn]. */
    fun knows(who: CastId, fact: Fact, turn: TurnId): Boolean {
        if (!timeline.isEstablished(fact, turn)) return false
        if (fact.public) return true
        return who in firstKnowers(fact) || fact.toldTo.any { it.who == who && timeline.isAtOrBefore(it.at, turn) }
    }

    /**
     * Whether, as far as [who] knows at the end of [turn], [fact] no longer holds: they know the fact that
     * replaced it. Someone who missed the change still believes the old fact, which is the point.
     */
    fun knowsSuperseded(who: CastId, fact: Fact, turn: TurnId): Boolean {
        val successor = fact.supersededBy?.let(scenario::fact) ?: return false
        return knows(who, successor, turn)
    }

    /** Who besides the protagonist learned [fact] as it was established. */
    fun firstKnowers(fact: Fact): Set<CastId> =
        fact.knownBy ?: scenario.turns[timeline.positionOf(fact.establishedIn)].present
}
