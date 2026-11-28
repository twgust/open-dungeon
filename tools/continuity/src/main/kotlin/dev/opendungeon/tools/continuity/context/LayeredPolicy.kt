package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn

/**
 * A transcript policy with knowledge layers before it, such as `recent:3+dated`: a short window of turns
 * that the layers' facts carry beyond. Layers come first, the way a prompt states what is known before
 * what just happened.
 */
internal class LayeredPolicy(private val base: ContextPolicy, private val layers: List<KnowledgeLayer>) :
    ContextPolicy {

    init {
        require(layers.isNotEmpty()) { "A layered policy needs at least one layer" }
        require(layers.distinct().size == layers.size) { "Each layer goes in once" }
        require(!(KnowledgeLayer.Ledger in layers && KnowledgeLayer.Dated in layers)) {
            "+ledger and +dated are two views of the same facts; pick one"
        }
    }

    override val name: String = base.name + layers.joinToString(separator = "") { "+${it.spec}" }

    override fun open(scenario: Scenario): ContextSession = Session(scenario, base.open(scenario))

    private inner class Session(private val scenario: Scenario, private val transcript: ContextSession) :
        ContextSession {
        private var latest: ScriptedTurn? = null

        override suspend fun advance(turn: ScriptedTurn) {
            transcript.advance(turn)
            latest = turn
        }

        override suspend fun contextFor(reader: Reader): List<ContextBlock> {
            val turn = latest ?: return transcript.contextFor(reader)
            return layers.mapNotNull { it.blockFor(reader, turn, scenario) } + transcript.contextFor(reader)
        }
    }
}
