package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.TurnMode

/**
 * A beat as the narrator reads it, rendered as AI Dungeon renders actions: what the player does or says becomes a
 * line starting with "> ", in the second person; the player's own story text, the opening and what a model wrote go
 * as they are. The same text is the story, the trigger scan and the last action alike.
 */
internal object ActionText {

    fun of(beat: Beat, setup: StorySetup): String = when (beat.kind) {
        Beat.Kind.Turn -> turn(beat, setup)
        Beat.Kind.Opening, Beat.Kind.Narration -> beat.text
    }

    private fun turn(beat: Beat, setup: StorySetup): String = when (beat.mode) {
        TurnMode.Do -> "$MARK${doing(beat.text.trim())}"
        TurnMode.Say -> "$MARK${saying(beat, setup)}"
        TurnMode.Think -> "${MARK}You think, ${quoted(beat.text.trim())}"
        TurnMode.Story -> beat.text
    }

    /**
     * "I climb the wall" as "You climb the wall.": first person turned to second outside quotes, and "You" put first
     * unless the player already wrote whom it is about. A line that ends without punctuation is given a full stop.
     */
    private fun doing(typed: String): String {
        val said = SecondPerson.of(typed)
        val line = when {
            typed.startsWith('"') || typed.startsWith(MY) || YOU.containsMatchIn(typed) -> said.capitalized()
            said.startsWith(SecondPerson.YOU, ignoreCase = true) -> said.capitalized()
            else -> "You ${said.lowered()}"
        }
        return if (line.lastOrNull()?.isLetterOrDigit() == true) "$line." else line
    }

    /** What the player says aloud, or to some alone when they said it so. */
    private fun saying(beat: Beat, setup: StorySetup): String {
        val only = beat.telling?.parts?.singleOrNull()?.heardBy as? Hearers.Only
        val to = only?.people?.mapNotNull { id -> setup.people.firstOrNull { it.id == id }?.tag() }
        val words = quoted(beat.text.trim())
        return if (to.isNullOrEmpty()) "You say, $words" else "You whisper to ${to.joinToString(" and ")}, $words"
    }

    private fun quoted(text: String): String = if (text.startsWith('"')) text else "\"$text\""

    private fun String.capitalized(): String = replaceFirstChar(Char::uppercaseChar)

    /** The first letter lowered, unless it starts a word in capitals, such as a name in an acronym. */
    private fun String.lowered(): String =
        if (getOrNull(1)?.isUpperCase() == true) this else replaceFirstChar(Char::lowercaseChar)

    private const val MARK = "> "
    private const val MY = "My "
    private val YOU = Regex("""\byou\b""", RegexOption.IGNORE_CASE)
}

/** First person turned to second, as AI Dungeon turns a Do: "I", "me", "my", "mine" and "myself", outside quotes. */
internal object SecondPerson {

    fun of(text: String): String = text.split('"').mapIndexed { at, part ->
        if (at % 2 == 1) part else turned(part, startsText = at == 0)
    }.joinToString("\"")

    private fun turned(part: String, startsText: Boolean): String = FIRST_PERSON.replace(part) { match ->
        val key = match.value.lowercase().replace(CURLY_APOSTROPHE, '\'')
        val word = SECOND.getValue(key)
        val before = part.substring(0, match.range.first).trimEnd()
        val startsSentence = (before.isEmpty() && startsText) || before.lastOrNull() in SENTENCE_ENDS
        // "I" is a capital wherever it stands, so only a sentence's start says "You"; other words keep their case.
        val capital = if (key.isFirstPerson()) startsSentence else match.value.first().isUpperCase()
        if (capital) word.replaceFirstChar(Char::uppercaseChar) else word
    }

    const val YOU = "you "

    private val SECOND = mapOf(
        "i'm" to "you're",
        "i am" to "you are",
        "i was" to "you were",
        "i've" to "you've",
        "i'll" to "you'll",
        "i'd" to "you'd",
        "myself" to "yourself",
        "mine" to "yours",
        "my" to "your",
        "me" to "you",
        "i" to "you",
    )

    private val FIRST_PERSON = Regex(
        """\b(I['’]m|I am|I was|I['’]ve|I['’]ll|I['’]d|myself|mine|my|me|I)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val SENTENCE_ENDS = setOf('.', '!', '?')

    private const val CURLY_APOSTROPHE = '\u2019'

    /** "I", "I'm", "I am" and the like, whose "I" is a capital wherever it stands. */
    private fun String.isFirstPerson(): Boolean = this == "i" || startsWith("i'") || startsWith("i ")
}
