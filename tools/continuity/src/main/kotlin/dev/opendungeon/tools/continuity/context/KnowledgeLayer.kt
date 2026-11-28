package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.ledger.Ledger as FactLedger

/**
 * A block of known facts a policy puts before its transcript, read from a [FactLedger]: the scenario's own record
 * for an oracle policy, or what a scraper wrote turn by turn. Both are shown the same way, so the two can be
 * compared fairly.
 */
internal sealed interface KnowledgeLayer {
    /** How the layer is named after a `+` in a policy spec. */
    val spec: String

    /** The block for [reader] from [ledger], or `null` when there is nothing to show. [scenario] gives names. */
    fun blockFor(reader: Reader, ledger: FactLedger, scenario: Scenario): ContextBlock?

    /** Public facts, for every reader: what the whole town knows, whether or not they were in the scene. */
    data object Common : KnowledgeLayer {
        override val spec: String = "common"

        override fun blockFor(reader: Reader, ledger: FactLedger, scenario: Scenario): ContextBlock? =
            ledger.entries.filter { it.public }.toBlock("What everyone knows")
    }

    /**
     * What the reader holds true now, undated, the way a state card reads: a fact they know replaced is left
     * out, and a change they missed leaves them believing the old fact.
     */
    data object Ledger : KnowledgeLayer {
        override val spec: String = "ledger"

        override fun blockFor(reader: Reader, ledger: FactLedger, scenario: Scenario): ContextBlock? {
            val view = View(reader, ledger, scenario)
            val heading = view.heading(narrator = "What is true now") { "What $it holds true now" }
            return view.known().filter { view.endOf(it) == null }.toBlock(heading)
        }
    }

    /**
     * Everything the reader knows, each fact dated: since when it held, and until when for one they know
     * was replaced. A story about last week can then be told as last week was.
     */
    data object Dated : KnowledgeLayer {
        override val spec: String = "dated"

        override fun blockFor(reader: Reader, ledger: FactLedger, scenario: Scenario): ContextBlock? {
            val view = View(reader, ledger, scenario)
            val lines = view.known().map { entry ->
                val since = entry.since.label
                val span = view.endOf(entry)?.let { "from $since until ${it.label}, no longer true" } ?: "since $since"
                "($span) ${entry.text}"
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

        override fun blockFor(reader: Reader, ledger: FactLedger, scenario: Scenario): ContextBlock? {
            if (reader !is Reader.Character) return null
            val name = scenario.member(reader.id)?.name ?: reader.id.value
            val gaps = ledger.entries.filterNot { ledger.knows(reader.id, it) }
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

/** The entries [reader] knows: all of them for the narrator, their own for a character. */
private class View(private val reader: Reader, private val ledger: FactLedger, private val scenario: Scenario) {
    private val who = (reader as? Reader.Character)?.id

    fun known(): List<LedgerEntry> = ledger.entries.filter { entry -> who == null || ledger.knows(who, entry) }

    /** When [entry] stopped holding, as far as the reader knows; `null` while it holds for them. */
    fun endOf(entry: LedgerEntry) = ledger.endFor(who, entry)

    /** The block's heading: [narrator]'s, or [character] given the character's name. */
    fun heading(narrator: String, character: (String) -> String): String = when (reader) {
        Reader.Narrator -> narrator
        is Reader.Character -> character(scenario.member(reader.id)?.name ?: reader.id.value)
    }
}

private fun List<LedgerEntry>.toBlock(heading: String): ContextBlock? = map { it.text }.toBlockOfLines(heading)

private fun List<String>.toBlockOfLines(heading: String): ContextBlock? =
    takeIf { it.isNotEmpty() }?.let { lines -> ContextBlock(heading, lines.joinToString(separator = "\n") { "- $it" }) }
