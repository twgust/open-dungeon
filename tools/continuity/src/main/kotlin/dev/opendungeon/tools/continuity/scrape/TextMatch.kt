package dev.opendungeon.tools.continuity.scrape

/**
 * Finds words a scraper copied from a turn, forgiving what copying through a model tends to change: curly
 * quotes and apostrophes, dashes, ellipses and runs of whitespace. Anything else must match exactly, so a
 * retold passage is not mistaken for the passage.
 */
internal object TextMatch {

    /** Where [needle] is in [text], as a range of [text]'s own characters, or `null` when it is not there. */
    fun locate(text: String, needle: String, from: Int = 0): IntRange? {
        val wanted = normalise(needle.trim()).first
        if (wanted.isEmpty()) return null
        val (haystack, origin) = normalise(text)
        val start = origin.indexOfFirst { it >= from }.takeIf { it >= 0 } ?: return null
        val at = haystack.indexOf(wanted, start)
        if (at < 0) return null
        return origin[at]..origin[at + wanted.length - 1]
    }

    /** [text] normalised, with the index in [text] each normalised character came from. */
    private fun normalise(text: String): Pair<String, IntArray> {
        val out = StringBuilder(text.length)
        val origin = ArrayList<Int>(text.length)
        var lastSpace = false
        text.forEachIndexed { index, char ->
            val mapped = when (char) {
                '‘', '’', '‛', '′' -> "'"
                '“', '”', '‟', '″' -> "\""
                '–', '—', '−' -> "-"
                '…' -> "..."
                else -> if (char.isWhitespace()) " " else char.toString()
            }
            if (mapped == " " && lastSpace) return@forEachIndexed
            lastSpace = mapped == " "
            mapped.forEach {
                out.append(it)
                origin += index
            }
        }
        return out.toString() to origin.toIntArray()
    }
}
