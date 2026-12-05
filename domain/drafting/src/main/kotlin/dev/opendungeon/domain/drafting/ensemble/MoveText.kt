package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act

/**
 * A move as kept, whatever the model wrapped around it: a line is the words said, in one pair of quotes; actions and
 * outcomes say nothing aloud, since every line is its own move, so a sentence with speech in it goes whole, tag and
 * all; and no move opens by saying again the move before it. Each rule leaves the text as written when following it would leave nothing.
 */
internal object MoveText {

    /** How far into a line a lead-in such as `Skippa says:` may run before its quote opens. */
    private const val LEAD_IN = 40

    /** The shortest stretch of the move before that counts as said again, so a shared "The" is never one. */
    private const val REPEAT = 12

    private val sentenceEnd = Regex("""(?<=[.!?…]["”]?)\s+""")

    /** [text], written as [act], kept as that move: [before] is the text of the beat it follows, if any. */
    fun of(act: Act, text: String, before: String?): String {
        val fresh = fresh(text, before)
        return when (act) {
            Act.Say -> spoken(fresh)
            else -> unspoken(fresh)
        }
    }

    /** [text] without an opening that says [before] again, near its start, behind a lead-in at most. */
    private fun fresh(text: String, before: String?): String {
        val said = before?.let(EnsembleText::unquoted).orEmpty()
        if (said.length < REPEAT) return text
        val at = text.indexOf(said)
        if (at !in 0..LEAD_IN) return text
        val rest = text.substring(at + said.length).trimStart('"', '“', '”', ' ', '\n')
        return rest.ifBlank { text }
    }

    /** The words said, in one pair of quotes: a lead-in before the opening quote is dropped. */
    private fun spoken(text: String): String {
        val open = text.indexOfFirst { it == '"' || it == '“' }
        val quote = if (open in 1..LEAD_IN) text.substring(open) else text
        return EnsembleText.quoted(if (EnsembleText.unquoted(quote).any(Char::isLetter)) quote else text)
    }

    /** [text] without its sentences that say anything aloud, a quote running over several sentences included. */
    private fun unspoken(text: String): String {
        var open = false
        val kept = text.trim().split(sentenceEnd).filter { sentence ->
            val speaks = open || sentence.any(::isQuote)
            open = sentence.fold(open) { inside, char -> opens(char, inside) }
            !speaks
        }
        return kept.joinToString(" ").ifBlank { text }
    }

    private fun isQuote(char: Char): Boolean = char == '"' || char == '“' || char == '”'

    /** Whether a quote is open after [char], given whether one was open before it. */
    private fun opens(char: Char, inside: Boolean): Boolean = when (char) {
        '“' -> true
        '”' -> false
        '"' -> !inside
        else -> inside
    }
}
