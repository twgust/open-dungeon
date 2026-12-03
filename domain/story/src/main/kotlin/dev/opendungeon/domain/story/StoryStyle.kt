package dev.opendungeon.domain.story

/**
 * How the player wants a story's beats written, kept with the story and changed at any time in play. Unlike a
 * direction, which is used once, the style and the [note] hold for every beat until the player changes them.
 */
public data class StoryStyle(
    val length: Length = Length.Medium,
    val dialogue: Dialogue = Dialogue.Balanced,
    val pace: Pace = Pace.Steady,
    /**
     * The author's note: the player's guidance for every next beat, such as "Dialogue-driven slice of life", sent
     * last, closest to what is written; `null` when there is none.
     */
    val note: String? = null,
) {

    /** How long a beat runs: everything the player reads of it, the narration and everyone's words together. */
    public enum class Length {
        /** One short paragraph, about a hundred tokens. */
        Short,

        /** One or two short paragraphs, about two hundred tokens: the default. */
        Medium,

        /** Up to three short paragraphs, about three hundred tokens. */
        Long,
    }

    /** How much of a beat is people talking, against what is told around them. */
    public enum class Dialogue {
        /** Mostly told; people speak when it matters. */
        Sparse,

        /** As the scene asks: the default. */
        Balanced,

        /** People talk a lot, in their own voices. */
        Rich,
    }

    /** How fast things happen from one beat to the next. */
    public enum class Pace {
        /** Each moment lingers, with room for detail and feeling. */
        Slow,

        /** The default. */
        Steady,

        /** Things happen; quiet moments pass quickly. */
        Brisk,
    }

    public companion object {
        /** Longest author's note: a few standing pointers, not a script. */
        public const val MAX_NOTE_LENGTH: Int = 1_000

        /** [text] as an author's note keeps it: trimmed and cut to length. */
        public fun note(text: String): String = text.trim().take(MAX_NOTE_LENGTH).trimEnd()
    }
}
