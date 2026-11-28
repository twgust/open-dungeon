package dev.opendungeon.tools.continuity.ledger

import dev.opendungeon.tools.continuity.scenario.Fact
import dev.opendungeon.tools.continuity.scenario.Knowledge
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.Timeline
import dev.opendungeon.tools.continuity.scenario.TurnId

/**
 * The ledger a perfect extraction step would keep: the scenario's own facts, with its record of who knows
 * them. It is the upper bound a scraped ledger is measured against.
 *
 * Facts written only for the judge ([Fact.check]) never go in: they would hand the reader the answer.
 */
internal object OracleLedger {

    /** The ledger as it stands at the end of [turn]. */
    fun at(scenario: Scenario, turn: TurnId): Ledger {
        val timeline = Timeline(scenario)
        val knowledge = Knowledge(scenario)

        fun moment(of: TurnId) = Moment(timeline.positionOf(of), of, timeline.whenOf(of))
        val established = scenario.facts.filter { !it.check && timeline.isEstablished(it, turn) }
        val ids = established.mapTo(HashSet()) { it.id }
        return Ledger(
            established.map { fact ->
                LedgerEntry(
                    id = EntryId(fact.id.value),
                    text = fact.text,
                    since = moment(fact.establishedIn),
                    public = fact.public,
                    knownBy = knowledge.firstKnowers(fact),
                    toldTo = fact.toldTo
                        .filter { timeline.isAtOrBefore(it.at, turn) }
                        .map { LedgerTelling(it.who, moment(it.at)) },
                    replacedBy = fact.supersededBy?.takeIf { it in ids }?.let { EntryId(it.value) },
                )
            },
        )
    }
}
