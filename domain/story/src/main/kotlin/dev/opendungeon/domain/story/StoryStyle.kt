package dev.opendungeon.domain.story

/**
 * How the player wants a story's beats written, kept with the story and changed at any time in play. Unlike a
 * direction, which is used once, the style and the [note] hold for every beat until the player changes them.
 */
public data class StoryStyle(
    val length: Length = Length.Medium,
    /**
     * The author's note: the player's guidance for every next beat, such as "Dialogue-driven slice of life", sent
     * last, closest to what is written; `null` when there is none.
     */
    val note: String? = null,
    /**
     * The most tokens the narrator is sent for a beat, everything together, its answer apart: how much of the story it
     * can read. A model with a smaller context gets what fits it.
     */
    val context: Int = DEFAULT_CONTEXT,
    /** Whether one narrator writes each beat, or the cast moves one short beat at a time. */
    val staging: Staging = Staging.Narrator,
) {
    init {
        require(context in MIN_CONTEXT..MAX_CONTEXT) { "A narrator reads at least a little, and not without end" }
    }

    /** How long a beat runs, as the player reads it on their phone: everything they read of it. */
    public enum class Length {
        /** About a third of a screen: a paragraph and a shorter one. */
        Short,

        /** About half a screen: the default. */
        Medium,

        /** About a whole screen. */
        Long,
    }

    public companion object {
        /** What a story is sent until the player chooses otherwise. */
        public const val DEFAULT_CONTEXT: Int = 8_000

        /** The least a narrator is sent: the setup and the latest turn, with little story. */
        public const val MIN_CONTEXT: Int = 1_000

        /** The most: past what any model holds today. */
        public const val MAX_CONTEXT: Int = 2_000_000

        /** The contexts the player chooses between, smallest first: AI Dungeon's tiers among them. */
        public val CONTEXTS: List<Int> = listOf(2_000, 4_000, DEFAULT_CONTEXT, 16_000, 32_000, 64_000, 128_000)

        /** Longest author's note: a few standing pointers, not a script. */
        public const val MAX_NOTE_LENGTH: Int = 1_000

        /** [text] as an author's note keeps it: trimmed and cut to length. */
        public fun note(text: String): String = text.trim().take(MAX_NOTE_LENGTH).trimEnd()
    }
}
