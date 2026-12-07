package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.drafting.ActionText
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.StorySetup

/**
 * What a model is asked to keep a story's chronicle: the lines a stretch of the story adds, and one line that folds
 * many.
 *
 * Lines are turning points, not a diary: outcomes and what they established, never the steps that led there. The
 * fewer and shorter they are, the more a narrator reading them keeps of the chain of causes. A line carries its own
 * cause and names its people, so it still reads once the lines around it are folded away.
 */
internal object ChroniclePrompt {

    /**
     * The lines [part], one or more exchanges, adds to a chronicle whose latest lines are [earlier], oldest first: at
     * most [most]. [marked] when the player asked, having just seen something significant happen.
     */
    fun read(
        setup: StorySetup,
        earlier: List<String>,
        part: List<Beat>,
        most: Int,
        marked: Boolean = false,
    ): List<ChatMessage> = listOf(
        ChatMessage.System(readSystem(most, marked)),
        ChatMessage.User(
            listOfNotNull(
                people(setup),
                if (earlier.isEmpty()) NOTHING_YET else earlier.joinToString("\n", prefix = "$SO_FAR\n") { "- $it" },
                part.joinToString("\n\n", prefix = "$NEXT_PART\n", transform = ActionText::of),
                READ_ASK,
            ).joinToString("\n\n"),
        ),
    )

    /** One line in place of [lines], a run of a chronicle whose lines before it are [earlier]. */
    fun fold(setup: StorySetup, earlier: List<String>, lines: List<String>): List<ChatMessage> = listOf(
        ChatMessage.System(FOLD),
        ChatMessage.User(
            listOfNotNull(
                people(setup),
                earlier.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$BEFORE\n") { "- $it" },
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

    /** The lines an answer to [read] holds, at most [most]; `null` when it holds no answer at all. */
    fun linesOf(answer: String, most: Int): List<String>? {
        val rows = answer.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        if (rows.isEmpty()) return null
        val marked = rows.filter { MARKER.containsMatchIn(it) }
        val lines = (marked.ifEmpty { rows })
            .map(::unwrapped)
            .filterNot { it.isEmpty() || NOTHING.matches(it) }
        return Passage.linesOf(lines.take(most).joinToString("\n"))
    }

    /** The line an answer to [fold] holds; `null` when it holds none. */
    fun lineOf(answer: String): String? = answer.lineSequence()
        // A line is cut to length by the same rule as any other, so it always makes a passage.
        .firstNotNullOfOrNull { row -> Passage.linesOf(unwrapped(row)).firstOrNull() }

    /** [row] without its list marker or the quotes and emphasis a model wraps it in, trimmed again after each. */
    private fun unwrapped(row: String): String = row.trim().replace(MARKER, "").trim().trim(*WRAPPING).trim()

    /** The system text for a read of at most [most] lines, asked for by the player when [marked]. */
    private fun readSystem(most: Int, marked: Boolean): String = READ
        .replace(MOST, if (most == 1) ONE_LINE else "at most $most lines")
        .replace(WHEN, if (marked) MARKED else UNMARKED)

    private const val YOU = "The player's character, \"you\":"
    private const val OTHERS = "Others:"
    private const val SO_FAR = "The summary so far, its latest lines:"
    private const val NOTHING_YET = "The summary so far: nothing yet."
    private const val NEXT_PART = "The next part of the story:"
    private const val READ_ASK = "Write the lines this part adds."
    private const val BEFORE = "The summary before them:"
    private const val TO_FOLD = "The lines to condense, oldest first:"
    private const val MOST = "{most}"
    private const val WHEN = "{when}"
    private const val UNMARKED = "Many parts add none."
    private const val MARKED =
        "The player just saw something significant happen, most likely near the end of this part: write the turning " +
            "point they saw. Only when there is truly none, answer with \"-\" alone."
    private const val ONE_LINE = "at most one line"
    private const val FOLD_ASK = "Condense them into one line."

    /** A list marker a model starts a line with: a dash, a bullet or a number. */
    private val MARKER = Regex("""^(?:[-*•–—]|\d+[.)])\s*""")

    /** An answer that says there is nothing to add, in words rather than with a lone dash. */
    private val NOTHING = Regex("""(?i)(none|nothing|no new (?:lines|events))\W*""")

    private val WRAPPING = charArrayOf('"', '“', '”', '*', '_', '`')

    private val READ =
        """
        You keep the summary of an interactive story: its turning points, one short line each, oldest first. A writer picking the story up reads it to know where things stand, what led there, and what still holds.

        You are given the summary so far and the next part of the story. Write the lines that part adds, if any.
        - Only turning points: outcomes and established facts that change what can come next. What someone decided or achieved; what was gained, lost, learned or revealed; who joined, left, died, promised or betrayed; where people went. Not the steps taken to get there. Never description, mood or small talk.
        - Combine what belongs together into one line.
        - Each line stands on its own: name people and places, never "he" or "it" from another line.
        - When an outcome follows from another, give the cause in the same line, after a colon: "Gus took Slippa to the store: no time for two hybrids."
        - Past tense, in as few words as keep the meaning.
        - Lines starting "> " are the player's character's own doing: name them, or say "you" if they have none.
        - Only what this part shows happened. Never guess, explain, judge or look ahead.
        - Never repeat what the summary already says.

        Write {most}. {when} Answer with the lines alone, each starting with "- ", or with "-" alone when the part adds no turning point.
        """.trimIndent()

    private val FOLD =
        """
        You keep the summary of an interactive story: its turning points, one short line each, oldest first. To keep it short, a run of its older lines is condensed into one.

        Condense the lines you are given into one line that keeps what still holds and what led there: outcomes and established facts, the most important first. Drop the steps, the details and whatever later lines made moot. Keep the causes: "because", "so", "after". The line stands on its own: name people and places. Never repeat what the summary before them says.

        One line of at most forty words, in the past tense. Answer with the line alone.
        """.trimIndent()
}
