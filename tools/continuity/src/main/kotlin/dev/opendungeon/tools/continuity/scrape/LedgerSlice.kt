package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.CastMember
import dev.opendungeon.tools.continuity.scenario.Scenario

/** Choosing which of the ledger's facts a scraper reads, so its prompt stays the same size as the ledger grows. */
internal object LedgerSlice {

    /**
     * At most [limit] facts that still hold, those bearing most on the turn first: about, or known to, the
     * people it names or the last scene held, the newest first among equals. Returned in the order written.
     */
    fun bearingOn(input: ReadInput, limit: Int): List<LedgerEntry> {
        val handles = Handles(input.scenario)
        val text = input.player.orEmpty() + " " + input.narration
        val lastPresent = input.scene?.present.orEmpty()
        val involved = input.scenario.cast.filter { it.id in lastPresent || handles.mentions(text, it) }.map { it.id }
        return ranked(input.ledger, limit) { entry -> involved.count { handles.concerns(entry, it) } }
    }

    /**
     * At most [limit] facts that still hold about [about], or containing any of [words], the best matches first:
     * what a scraper finds when it looks something up. Returned in the order written.
     */
    fun search(
        ledger: Ledger,
        scenario: Scenario,
        about: Set<CastId>,
        words: List<String>,
        limit: Int,
    ): List<LedgerEntry> {
        val handles = Handles(scenario)
        val wanted = words.map { it.lowercase() }.filter { it.length >= Handles.MIN_HANDLE }

        fun score(entry: LedgerEntry): Int {
            val text = entry.text.lowercase()
            return about.count { handles.concerns(entry, it) } + wanted.count { it in text }
        }
        return ranked(ledger, limit, ::score).filter { score(it) > 0 }
    }

    private fun ranked(ledger: Ledger, limit: Int, score: (LedgerEntry) -> Int): List<LedgerEntry> =
        // The ledger lists entries in the order they were written, so a later position is a newer fact.
        ledger.current.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<LedgerEntry>> {
                    score(it.value)
                }.thenByDescending { it.index },
            )
            .take(limit)
            .sortedBy { it.index }
            .map { it.value }
}

/**
 * The words a text names a cast member by: their id ("mom") and each part of their name, less the parts they
 * share with the protagonist, such as a family name. Matched as whole words, ignoring case.
 */
internal class Handles(private val scenario: Scenario) {
    private val shared = words(scenario.protagonist.name)
    private val patterns = scenario.cast.associate { member ->
        val handles = (words(member.name) - shared) + member.id.value.lowercase()
        val alternatives = handles.joinToString(separator = "|", prefix = "\\b(", postfix = ")\\b") { Regex.escape(it) }
        member.id to Regex(alternatives, RegexOption.IGNORE_CASE)
    }

    fun mentions(text: String, member: CastMember): Boolean = patterns.getValue(member.id).containsMatchIn(text)

    /** Whether [entry] is about [who], or [who] knows it. */
    fun concerns(entry: LedgerEntry, who: CastId): Boolean =
        who in entry.knownBy || entry.toldTo.any { it.who == who } ||
            scenario.member(who)?.let { mentions(entry.text, it) } == true

    private fun words(name: String): Set<String> =
        name.lowercase().split(Regex("""[^\p{L}]+""")).filter { it.length >= MIN_HANDLE }.toSet()

    companion object {
        const val MIN_HANDLE = 3
    }
}
