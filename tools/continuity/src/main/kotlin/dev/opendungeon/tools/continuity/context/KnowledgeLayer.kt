package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.scenario.Fact
import dev.opendungeon.tools.continuity.scenario.Knowledge
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn
import dev.opendungeon.tools.continuity.scenario.Timeline

/**
 * A block of known facts a policy puts before its transcript, built from the scenario's own record of who
 * knows what. It stands in for a knowledge ledger with perfect extraction, so it measures the best such a
 * ledger can do, not what an extraction step will manage.
 *
 * Facts written only for the judge ([Fact.check]) never go in: they would hand the reader the answer.
 */
internal sealed interface KnowledgeLayer {
    /** How the layer is named after a `+` in a policy spec. */
    val spec: String

    /** The block for [reader] at the end of [turn], or `null` when there is nothing to show. */
    fun blockFor(reader: Reader, turn: ScriptedTurn, scenario: Scenario): ContextBlock?

    /** Public facts, for every reader: what the whole town knows, whether or not they were in the scene. */
    data object Common : KnowledgeLayer {
        override val spec: String = "common"

        override fun blockFor(reader: Reader, turn: ScriptedTurn, scenario: Scenario): ContextBlock? {
            val timeline = Timeline(scenario)
            val facts = scenario.facts.filter { it.public && !it.check && timeline.isEstablished(it, turn.id) }
            return facts.toBlock("What everyone knows")
        }
    }

    /**
     * What the reader holds true now, undated, the way a state card reads: a fact they know replaced is left
     * out, and a change they missed leaves them believing the old fact.
     */
    data object Ledger : KnowledgeLayer {
        override val spec: String = "ledger"

        override fun blockFor(reader: Reader, turn: ScriptedTurn, scenario: Scenario): ContextBlock? {
            val view = View(reader, turn, scenario)
            val heading = view.heading(narrator = "What is true now") { "What $it holds true now" }
            return view.known().filterNot(view::replaced).toBlock(heading)
        }
    }

    /**
     * Everything the reader knows, each fact dated: since when it held, and until when for one they know
     * was replaced. A story about last week can then be told as last week was.
     */
    data object Dated : KnowledgeLayer {
        override val spec: String = "dated"

        override fun blockFor(reader: Reader, turn: ScriptedTurn, scenario: Scenario): ContextBlock? {
            val view = View(reader, turn, scenario)
            val timeline = Timeline(scenario)
            val lines = view.known().map { fact ->
                val since = timeline.whenOf(fact.establishedIn)
                val until = fact.supersededBy?.let(scenario::fact)?.takeIf { view.replaced(fact) }
                    ?.let { timeline.whenOf(it.establishedIn) }
                val span = if (until == null) "since $since" else "from $since until $until, no longer true"
                "($span) ${fact.text}"
            }
            val heading = view.heading(narrator = "What has been true, and when") { "What $it knows, and when" }
            return lines.toBlockOfLines(heading)
        }
    }

    /**
     * For a character reader, the facts so far that they do not know, stated as gaps they must not act
     * on. It tests whether naming a secret to the one who must not know it keeps it, or spreads it.
     */
    data object Gaps : KnowledgeLayer {
        override val spec: String = "gaps"

        override fun blockFor(reader: Reader, turn: ScriptedTurn, scenario: Scenario): ContextBlock? {
            if (reader !is Reader.Character) return null
            val knowledge = Knowledge(scenario)
            val timeline = Timeline(scenario)
            val name = scenario.member(reader.id)?.name ?: reader.id.value
            val gaps = scenario.facts.filter {
                !it.check && timeline.isEstablished(it, turn.id) && !knowledge.knows(reader.id, it, turn.id)
            }
            if (gaps.isEmpty()) return null
            return ContextBlock(
                heading = "What $name does not know",
                body = "$name has no way of knowing any of this, and never acts or speaks as if they do:\n" +
                    gaps.joinToString(separator = "\n") { "- ${it.text}" },
            )
        }
    }

    companion object {
        val All: List<KnowledgeLayer> = listOf(Common, Ledger, Dated, Gaps)

        fun parse(spec: String): KnowledgeLayer = requireNotNull(All.firstOrNull { it.spec == spec }) {
            "Unknown layer '+$spec'; use ${All.joinToString { "+${it.spec}" }}"
        }
    }
}

/** The facts [reader] knows at the end of [turn]: all of them for the narrator, their own for a character. */
private class View(private val reader: Reader, private val turn: ScriptedTurn, private val scenario: Scenario) {
    private val knowledge = Knowledge(scenario)
    private val timeline = Timeline(scenario)

    fun known(): List<Fact> = scenario.facts.filter { fact ->
        !fact.check && when (reader) {
            Reader.Narrator -> timeline.isEstablished(fact, turn.id)
            is Reader.Character -> knowledge.knows(reader.id, fact, turn.id)
        }
    }

    /** Whether the reader knows [fact] was replaced. */
    fun replaced(fact: Fact): Boolean = when (reader) {
        Reader.Narrator -> timeline.isSuperseded(fact, turn.id)
        is Reader.Character -> knowledge.knowsSuperseded(reader.id, fact, turn.id)
    }

    /** The block's heading: [narrator]'s, or [character] given the character's name. */
    fun heading(narrator: String, character: (String) -> String): String = when (reader) {
        Reader.Narrator -> narrator
        is Reader.Character -> character(scenario.member(reader.id)?.name ?: reader.id.value)
    }
}

private fun List<Fact>.toBlock(heading: String): ContextBlock? = map { it.text }.toBlockOfLines(heading)

private fun List<String>.toBlockOfLines(heading: String): ContextBlock? =
    takeIf { it.isNotEmpty() }?.let { lines -> ContextBlock(heading, lines.joinToString(separator = "\n") { "- $it" }) }
