package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.ledger.KnowledgeSource
import dev.opendungeon.tools.continuity.ledger.KnowledgeTracker
import dev.opendungeon.tools.continuity.ledger.OracleKnowledge
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn

/**
 * A transcript policy fed by a [KnowledgeSource], with knowledge layers before it, such as `recent:3+dated`:
 * a short window of turns that the layers' facts carry beyond. Layers come first, the way a prompt states
 * what is known before what just happened.
 *
 * The transcript reads each turn as the source perceived it, so with a scraper both who saw what and what
 * is known come from the scraper alone.
 */
internal class KnowledgePolicy(
    private val base: ContextPolicy,
    private val layers: List<KnowledgeLayer>,
    private val source: KnowledgeSource = OracleKnowledge,
) : ContextPolicy {

    init {
        require(layers.isNotEmpty() || source != OracleKnowledge) {
            "A policy on the scenario's own knowledge needs at least one layer"
        }
        require(layers.distinct().size == layers.size) { "Each layer goes in once" }
        require(!(KnowledgeLayer.Ledger in layers && KnowledgeLayer.Dated in layers)) {
            "+ledger and +dated are two views of the same facts; pick one"
        }
    }

    override val name: String = base.name + layers.joinToString(separator = "") { "+${it.spec}" } + source.suffix

    override fun open(scenario: Scenario): ContextSession =
        Session(scenario, base.open(scenario), source.open(scenario))

    private inner class Session(
        private val scenario: Scenario,
        private val transcript: ContextSession,
        private val knowledge: KnowledgeTracker,
    ) : ContextSession {

        override suspend fun advance(turn: ScriptedTurn) {
            transcript.advance(knowledge.advance(turn))
        }

        override suspend fun contextFor(reader: Reader): List<ContextBlock> =
            layers.mapNotNull { it.blockFor(reader, knowledge.ledger, scenario) } + transcript.contextFor(reader)
    }
}
