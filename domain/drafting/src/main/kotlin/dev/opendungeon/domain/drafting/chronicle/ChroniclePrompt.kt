package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.drafting.ActionText
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.StorySetup

/**
 * What a model is asked to keep a story's chronicle: the lines an exchange adds, and one line that folds many.
 *
 * Lines are events, not prose: the fewer words, the more a narrator reading them keeps of the chain of causes. A line
 * carries its own cause, so the chain still reads once the beats between are gone.
 */
internal object ChroniclePrompt {

    /** The lines [exchange] adds to a chronicle whose latest lines are [earlier], oldest first. */
    fun read(setup: StorySetup, earlier: List<String>, exchange: List<Beat>): List<ChatMessage> = listOf(
        ChatMessage.System(READ),
        ChatMessage.User(
            listOfNotNull(
                people(setup),
                if (earlier.isEmpty()) NOTHING_YET else earlier.joinToString("\n", prefix = "$SO_FAR\n") { "- $it" },
                exchange.joinToString("\n\n", prefix = "$NEXT_PART\n", transform = ActionText::of),
                READ_ASK,
            ).joinToString("\n\n"),
        ),
    )

    /** One line in place of [lines], the oldest of a chronicle grown long. */
    fun fold(setup: StorySetup, lines: List<String>): List<ChatMessage> = listOf(
        ChatMessage.System(FOLD),
        ChatMessage.User(
            listOfNotNull(
                people(setup),
                lines.joinToString("\n", prefix = "$TO_FOLD\n") { "- $it" },
                FOLD_ASK,
            ).joinToString("\n\n"),
        ),
    )

    /** Who is who, so lines name people as the story does; `null` while nobody has a name. */
    private fun people(setup: StorySetup): String? {
        val you = setup.protagonist?.name?.trim()?.takeIf(String::isNotEmpty)
        val others = setup.cast.mapNotNull { it.name?.trim()?.takeIf(String::isNotEmpty) }
        return listOfNotNull(
            you?.let { "$YOU $it." },
            others.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "$OTHERS ", postfix = "."),
        ).joinToString("\n").ifEmpty { null }
    }

    /** The lines an answer to [read] holds, at most [MAX_LINES]; `null` when it holds no answer at all. */
    fun linesOf(answer: String): List<String>? {
        val rows = answer.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        if (rows.isEmpty()) return null
        val marked = rows.filter { MARKER.containsMatchIn(it) }
        val lines = (marked.ifEmpty { rows })
            .map(::unwrapped)
            .filterNot { it.isEmpty() || NOTHING.matches(it) }
        return Passage.linesOf(lines.take(MAX_LINES).joinToString("\n"))
    }

    /** The line an answer to [fold] holds; `null` when it holds none. */
    fun lineOf(answer: String): String? = answer.lineSequence()
        // A line is cut to length by the same rule as any other, so it always makes a passage.
        .firstNotNullOfOrNull { row -> Passage.linesOf(unwrapped(row)).firstOrNull() }

    /** [row] without its list marker or the quotes and emphasis a model wraps it in, trimmed again after each. */
    private fun unwrapped(row: String): String = row.trim().replace(MARKER, "").trim().trim(*WRAPPING).trim()

    /** The most lines one exchange adds: an exchange that needs more is long enough to be cut down. */
    const val MAX_LINES: Int = 3

    private const val YOU = "The player's character, \"you\":"
    private const val OTHERS = "Others:"
    private const val SO_FAR = "The summary so far, its latest lines:"
    private const val NOTHING_YET = "The summary so far: nothing yet."
    private const val NEXT_PART = "The next part of the story:"
    private const val READ_ASK = "Write the lines this part adds."
    private const val TO_FOLD = "The lines to condense, oldest first:"
    private const val FOLD_ASK = "Condense them into one line."

    /** A list marker a model starts a line with: a dash, a bullet or a number. */
    private val MARKER = Regex("""^(?:[-*•–—]|\d+[.)])\s*""")

    /** An answer that says there is nothing to add, in words rather than with a lone dash. */
    private val NOTHING = Regex("""(?i)(none|nothing|no new (?:lines|events))\W*""")

    private val WRAPPING = charArrayOf('"', '“', '”', '*', '_', '`')

    private val READ =
        """
        You keep the summary of an interactive story: its key events, one short line each, oldest first. A writer picking the story up reads it to see where things stand and what led there.

        You are given the summary so far and the next part of the story. Write the lines that part adds.
        - Only what changes the story: what someone did or decided, what happened to whom, what was found, learned, lost, given, named or promised, who came or went. Leave out description, mood, small talk and whatever changes nothing.
        - One event a line, in the past tense, in as few words as keep its meaning.
        - When an event follows from another, give the reason in the same line, after a colon: "Gus took Slippa to the store: no time for two hybrids."
        - Name people by name. Lines starting "> " are the player's character's own doing: call them by their name, or "you" if they have none.
        - Only what this part shows happened. Never guess, explain, judge or look ahead.
        - Never repeat what the summary already says.

        Usually one or two lines, never more than three, none when nothing changed. Answer with the lines alone, each starting with "- ", or with "-" alone when the part adds nothing.
        """.trimIndent()

    private val FOLD =
        """
        You keep the summary of an interactive story: its key events, one short line each, oldest first. Its oldest lines have grown many.

        Condense the lines you are given into one line that keeps what still matters for the story: who did what, what came of it, and what still holds. Leave out what no longer matters. Keep the causes: "because", "so", "after".

        One line of at most fifty words, in the past tense, naming people as the lines do. Answer with the line alone.
        """.trimIndent()
}
