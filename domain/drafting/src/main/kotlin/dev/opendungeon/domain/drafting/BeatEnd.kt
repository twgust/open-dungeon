package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.StoryStyle

/**
 * How many words a beat runs to, as the player reads it: a phone screen of the app's serif holds about
 * [ContextRules.WORDS_PER_SCREEN], so Short is a third of a screen, Medium half of one and Long a whole one.
 *
 * The narrator is asked for [target], its middle, so it paces a whole moment to fit; a beat that still runs past [max]
 * is ended between [min] and [max].
 */
internal data class WordWindow(val min: Int, val max: Int) {
    init {
        require(min in 1..max) { "A beat ends somewhere between at least a word and its most" }
    }

    /** What the narrator is asked for: the window's middle, to the nearest five words. */
    val target: Int get() = (min + max + ROUNDING) / 2 / ROUNDING * ROUNDING

    companion object {
        fun of(length: StoryStyle.Length): WordWindow = when (length) {
            StoryStyle.Length.Short -> WordWindow(SHORT_MIN, SHORT_MAX)
            StoryStyle.Length.Medium -> WordWindow(MEDIUM_MIN, MEDIUM_MAX)
            StoryStyle.Length.Long -> WordWindow(LONG_MIN, LONG_MAX)
        }

        private const val ROUNDING = 5

        private const val SHORT_MIN = 40
        private const val SHORT_MAX = 55
        private const val MEDIUM_MIN = 65
        private const val MEDIUM_MAX = 85
        private const val LONG_MIN = 130
        private const val LONG_MAX = 160
    }
}

/**
 * Where a beat ends when the model would run on: cut mechanically, never by asking the model for a length, since a
 * model asked to fit a length rounds its beat off, and a beat should lead into the next one instead.
 *
 * The beat ends at the best break the window allows: a paragraph's end, else a sentence's, else before a joining word
 * such as "and" or "then", or after a comma, ending on an ellipsis. Only when the window holds none of those is it cut
 * after its last whole word. An open quote is closed wherever a sentence is cut inside it.
 */
internal object BeatEnd {

    /** How many words [text] has, as the player reads them. */
    fun words(text: String): Int = WORD.findAll(text).count()

    /** [text], which runs past [window], ended at its best break within it. */
    fun within(text: String, window: WordWindow): String = endAt(text, window.min, window.max)

    /**
     * [text], which a model stopped writing at a token limit, ended on its last whole sentence, or at its best break
     * in its last half when it has none there. A text that already ends on a whole sentence is kept as it is.
     */
    fun afterCutOff(text: String): String {
        if (endsSentence(text)) return text
        val words = words(text)
        if (words == 0) return text
        return endAt(text, (words / 2).coerceAtLeast(1), words, cutOff = true)
    }

    private fun endAt(text: String, min: Int, max: Int, cutOff: Boolean = false): String {
        val wordEnds = WORD.findAll(text).map { it.range.last + 1 }.toList()

        fun wordsBefore(at: Int) = wordEnds.count { it <= at }

        fun fits(at: Int) = wordsBefore(at) in min..max

        // A cut-off text loses its unfinished end, so its last whole sentence is worth more than an earlier paragraph.
        val kinds = if (cutOff) listOf(Break.Sentence, Break.Paragraph) else listOf(Break.Paragraph, Break.Sentence)
        for (kind in kinds) {
            kind.positions(text).lastOrNull(::fits)?.let { return text.substring(0, it).trimEnd() }
        }
        Break.Clause.positions(text).lastOrNull(::fits)?.let { return trailOff(text, it) }
        val lastWord = wordEnds.getOrNull(max - 1) ?: wordEnds.last()
        return trailOff(text, lastWord)
    }

    /** [text] cut mid-sentence at [at]: without the dangling comma or dash, trailing off, any open quote closed. */
    private fun trailOff(text: String, at: Int): String {
        val kept = text.substring(0, at).trimEnd().trimEnd(*DANGLING).trimEnd()
        val paragraph = kept.substringAfterLast('\n')
        val straightOpen = paragraph.count { it == '"' } % 2 == 1
        val curlyOpen = paragraph.count { it == '“' } > paragraph.count { it == '”' }
        return buildString {
            append(kept).append(ELLIPSIS)
            if (straightOpen) append('"')
            if (curlyOpen) append('”')
        }
    }

    private fun endsSentence(text: String): Boolean = SENTENCE_END.containsMatchIn(text.trimEnd())

    /** The kinds of place a beat can end, best first; each knows where in a text it falls. */
    private enum class Break(private val pattern: Regex, private val atStart: Boolean) {
        /** Before a line break. */
        Paragraph(Regex("""\S(?=[ \t]*\n)"""), atStart = false),

        /** After a sentence's closing mark and any closing quote, where a space follows. */
        Sentence(Regex("""[.!?…]+["'”’)\]]*(?=\s)"""), atStart = false),

        /** Before a joining word, or after a comma, semicolon, colon or dash: mid-sentence, where it leads on. */
        Clause(
            Regex("""(?<=\s)(?i:and|then|but|while|until|when|as|so|before|after|because)\b|(?<=[,;:—–])\s"""),
            atStart = true,
        ),
        ;

        /** Where in [text] a beat ending at this break is cut, in order. */
        fun positions(text: String): List<Int> = pattern.findAll(text)
            .map { if (atStart) it.range.first else it.range.last + 1 }
            .toList()
    }

    private val WORD = Regex("""\S+""")
    private val SENTENCE_END = Regex("""[.!?…]+["'”’)\]]*$""")
    private val DANGLING = charArrayOf(',', ';', ':', '—', '–', '-')
    private const val ELLIPSIS = "…"
}
