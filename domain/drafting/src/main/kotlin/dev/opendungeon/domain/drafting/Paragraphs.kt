package dev.opendungeon.domain.drafting

/**
 * A beat laid out the way it reads best on a phone: every line someone says, and every action, in a paragraph of its
 * own, so what someone does stands apart from what they say. Done in code, whatever the model wrote.
 */
internal object Paragraphs {

    /** An action, between asterisks. */
    private val ACTION = Regex("""\*[^*\n]+\*""")

    /**
     * Where one paragraph ends and the next begins: before a quote that opens a new sentence, and after a quote that
     * ends on a full stop, when a new sentence or quote follows. A quote that runs on into its tag, as in
     * `"Fine," she says.` or `"Really?" Priya asks.`, stays with it.
     */
    private val BREAK = Regex(
        """(?<=[.!?…][”"’)]?)\s+(?=[“"]\S)|(?<=[.…][”"])\s+(?=[\p{Lu}*“"])""",
    )

    private val PARAGRAPH = Regex("""\n\s*\n""")

    /** [text] with every action and every line said in a paragraph of its own. Leading whitespace is kept. */
    fun of(text: String): String {
        val lead = text.takeWhile(Char::isWhitespace)
        val laid = text.trim().split(PARAGRAPH)
            .flatMap(::actionsApart)
            .flatMap { it.split(BREAK) }
            .map(String::trim)
            .filter(String::isNotEmpty)
            .joinToString("\n\n")
        return lead + laid
    }

    private fun actionsApart(paragraph: String): List<String> {
        val pieces = mutableListOf<String>()
        var at = 0
        ACTION.findAll(paragraph).forEach { action ->
            pieces += paragraph.substring(at, action.range.first)
            pieces += action.value
            at = action.range.last + 1
        }
        pieces += paragraph.substring(at)
        return pieces
    }
}
