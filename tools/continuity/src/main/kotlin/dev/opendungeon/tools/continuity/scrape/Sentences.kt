package dev.opendungeon.tools.continuity.scrape

/**
 * A narration cut into numbered sentences, so a scraper can point at the private ones by number instead of
 * copying them: a copy through a model drifts ("you slide" becomes "Alex slides"), and a passage that cannot
 * be found would otherwise stay open to everyone present.
 */
internal class Sentences(private val narration: String) {

    /** Each sentence's characters in the narration, in order; sentence n is at index n - 1. */
    val ranges: List<IntRange> = buildList {
        var start = narration.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 } ?: return@buildList
        END.findAll(narration).forEach { end ->
            val last = end.range.first + end.value.trimEnd().length - 1
            if (last >= start) add(start..last)
            start = end.range.last + 1
        }
        val tail = narration.substring(start).trimEnd()
        if (tail.isNotEmpty()) add(start until start + tail.length)
    }

    val count: Int get() = ranges.size

    /** The narration with each sentence marked by its number, as the scraper reads it. */
    fun numbered(): String = ranges.withIndex().joinToString(separator = " ") { (index, range) ->
        "[${index + 1}] ${narration.substring(range)}"
    }

    /**
     * The passages sentences [numbers] make, each a run of neighbouring sentences, in story order. Numbers
     * outside the narration are left out.
     */
    fun passages(numbers: Collection<Int>): List<IntRange> {
        val wanted = numbers.filter { it in 1..count }.distinct().sorted()
        val runs = mutableListOf<MutableList<Int>>()
        wanted.forEach { n -> if (runs.lastOrNull()?.last() == n - 1) runs.last() += n else runs += mutableListOf(n) }
        return runs.map { run -> ranges[run.first() - 1].first..ranges[run.last() - 1].last }
    }

    private companion object {
        /** A sentence ends at ., ! or ? (or an ellipsis), with any closing quotes or brackets, before whitespace. */
        val END = Regex("""(?<=[.!?…])["'’”)\]]*\s+""")
    }
}
