package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act

/**
 * A move as kept, whatever the model wrapped around it: a line is the words said, in one pair of quotes; an action
 * says nothing aloud, since the same person's line is its own move; and no move opens by saying again the move
 * before it. Each rule leaves the text as written when following it would leave nothing.
 */
internal object MoveText {

    /** How far into a line a lead-in such as `Skippa says:` may run before its quote opens. */
    private const val LEAD_IN = 40

    /** The shortest stretch of the move before that counts as said again, so a shared "The" is never one. */
    private const val REPEAT = 12

    private val speech = Regex("""["“][^"“”]*["”]""")
    private val spaces = Regex("""\s{2,}""")

    /** [text], written as [act], kept as that move: [before] is the text of the beat it follows, if any. */
    fun of(act: Act, text: String, before: String?): String {
        val fresh = fresh(text, before)
        return when (act) {
            Act.Say -> spoken(fresh)
            Act.Do -> unspoken(fresh)
            else -> fresh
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

    /** [text] with anything said aloud taken out. */
    private fun unspoken(text: String): String {
        val done = text.replace(speech, " ").replace(spaces, " ").trim()
        return if (done.any(Char::isLetter)) done else text
    }
}
