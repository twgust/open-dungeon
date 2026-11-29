package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Told

/**
 * What a narrator who leaves people's words to them has written so far, read into parts: prose everyone present
 * perceives, passages marked as the player's character's alone, and the cue where it stopped for someone to speak.
 *
 * The narrator marks a private passage `<you>like this</you>` and a cue `[[Name]]`. While it is still writing, a
 * mark it has only begun is held back rather than shown, so the player never sees half a tag.
 */
internal data class NarratorText(
    /** The prose up to the cue, or all of it, in order. A part opens a paragraph where the narrator began one. */
    val parts: List<Told>,
    /** The name the narrator cued, if it stopped for someone; anything it wrote after the cue is not part of the beat. */
    val cue: String?,
    /** Whether a blank line or a line break came right before the cue: the line it stands for is its own paragraph. */
    val cueOnOwnLine: Boolean,
    /**
     * Whether it stopped where it began to quote someone in the open, with no cue before that: words that are not the
     * narrator's to write. What follows is not part of the beat. Quotes inside a private passage are thoughts, and stay.
     */
    val quoted: Boolean = false,
) {
    companion object {
        private const val OPEN = "<you>"
        private const val CLOSE = "</you>"
        private const val CUE_OPEN = "[["

        /** A private mark however the narrator spelled it: `<You>`, `< /you >` and the like. */
        private val LOOSE_TAG = Regex("""<\s*(/?)\s*you\s*>""", RegexOption.IGNORE_CASE)

        /** A cue's brackets escaped, as `\[\[Name\]\]`, the way a model used to Markdown now and then writes them. */
        private val ESCAPED_BRACKET = Regex("""\\([\[\]])""")

        /** [raw] with its private marks spelled as [OPEN] and [CLOSE], and its cues' brackets bare. */
        fun marked(raw: String): String = raw
            .replace(LOOSE_TAG) { if (it.groupValues[1].isEmpty()) OPEN else CLOSE }
            .replace(ESCAPED_BRACKET) { it.groupValues[1] }

        /** What can stand right before a quote that opens, or right after one: a dash, an ellipsis, a bracket. */
        private const val OPENERS = "\u2014\u2013-(\u2026"
        private val CUE = Regex("""\[\[\s*([^\]\n]{1,80}?)\s*]]""")
        private val PARAGRAPH = Regex("""\n\s*\n""")
        private val SPACES = Regex("""[ \t]*\n[ \t]*|[ \t]{2,}""")

        /**
         * Reads [raw]. When it is not [finished], a mark it ends partway through is held back; once finished, an
         * unclosed private passage runs to the end, and a cue never closed is dropped.
         *
         * @param opensParagraph whether the first part starts a paragraph of its own, as after a line someone spoke
         *   on its own line.
         */
        fun read(written: String, finished: Boolean, opensParagraph: Boolean = false): NarratorText {
            val raw = marked(written)
            val cue = CUE.find(raw)
            val quote = firstQuote(raw)
            if (quote != null && (cue == null || quote < cue.range.first)) {
                return NarratorText(
                    parts(raw.substring(0, quote), opensParagraph),
                    cue = null,
                    cueOnOwnLine = false,
                    quoted = true,
                )
            }
            val prose = when {
                cue != null -> raw.substring(0, cue.range.first)
                finished -> raw.substringBefore(CUE_OPEN)
                else -> raw.withoutPartialMark()
            }
            val name = cue?.groupValues?.get(1)?.substringBefore(':')?.trim()?.takeIf(String::isNotEmpty)
            val onOwnLine = prose.trimEnd(' ', '\t').let { it.isEmpty() || it.endsWith('\n') }
            return NarratorText(parts(prose, opensParagraph), name, onOwnLine)
        }

        /**
         * Where [raw] first opens a quotation outside a private passage: a double quote, a curly one, or a single quote
         * that starts a word, as `'Course you do,'` does. An apostrophe inside a word, as in "don't", is not one.
         */
        fun firstQuote(raw: String): Int? {
            var private = false
            var at = 0
            while (at < raw.length) {
                when {
                    raw.startsWith(OPEN, at) -> private = true.also { at += OPEN.length - 1 }
                    raw.startsWith(CLOSE, at) -> private = false.also { at += CLOSE.length - 1 }
                    !private && raw.opensQuote(at) -> return at
                }
                at++
            }
            return null
        }

        private fun String.opensQuote(at: Int): Boolean {
            val char = this[at]
            if (char == '"' || char == '\u201C' || char == '\u00AB') return true
            if (char != '\'' && char != '\u2018') return false
            val before = getOrNull(at - 1)
            val after = getOrNull(at + 1)
            return (before == null || before.isWhitespace() || before in OPENERS) && after != null &&
                (after.isLetter() || after in OPENERS)
        }

        /** [this] without a mark it ends partway through: an unclosed cue, or the start of a tag. */
        private fun String.withoutPartialMark(): String {
            val cueAt = lastIndexOf(CUE_OPEN)
            var text = if (cueAt >= 0) substring(0, cueAt) else this
            if (text.endsWith('[')) text = text.dropLast(1)
            val tagAt = text.lastIndexOf('<')
            if (tagAt >= 0) {
                val tail = text.substring(tagAt)
                if (OPEN.startsWith(tail) || CLOSE.startsWith(tail)) text = text.substring(0, tagAt)
            }
            return text
        }

        /** The prose cut into paragraphs, and each paragraph into what everyone perceives and what is yours alone. */
        private fun parts(prose: String, opensParagraph: Boolean): List<Told> {
            val parts = mutableListOf<Told>()
            var private = false
            var paragraphStart = opensParagraph
            PARAGRAPH.split(prose).forEach { paragraph ->
                var rest = paragraph
                while (rest.isNotEmpty()) {
                    val mark = if (private) CLOSE else OPEN
                    val at = rest.indexOf(mark)
                    val piece = if (at < 0) rest else rest.substring(0, at)
                    val text = piece.replace(OPEN, "").replace(CLOSE, "").replace(SPACES, " ").trim()
                    if (text.isNotEmpty()) {
                        parts +=
                            Told(text, if (private) Hearers.You else Hearers.Present, opensParagraph = paragraphStart)
                        paragraphStart = false
                    }
                    if (at < 0) break
                    private = !private
                    rest = rest.substring(at + mark.length)
                }
                paragraphStart = true
            }
            if (parts.isNotEmpty() && !opensParagraph) parts[0] = parts[0].copy(opensParagraph = false)
            return parts
        }
    }
}
