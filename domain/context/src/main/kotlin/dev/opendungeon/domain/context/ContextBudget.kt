package dev.opendungeon.domain.context

/**
 * How many characters of story a narrator is given: [window] for the beats told word for word, [memory] for the
 * ledger's facts beside them. The setup, the cards and the instructions come on top.
 */
public data class ContextBudget(val window: Int, val memory: Int) {
    init {
        require(window > 0) { "A window holds at least the newest beat" }
        require(memory >= 0) { "memory must be >= 0, was $memory" }
    }

    public companion object {
        /** About five thousand tokens of story: what the continuity harness measured, and what most models hold. */
        public val Default: ContextBudget = ContextBudget(window = 12_000, memory = 8_000)

        /**
         * The budget for a model that holds [contextLength] tokens, leaving room for its reply: [tunedOutput] when the
         * player capped it, else what the model may write, up to [OUTPUT_RESERVE]. A model that holds the default
         * with room to spare gets the default, since a longer context is not a better one; a smaller one gets less,
         * window and memory alike. An unknown [contextLength] gets the default.
         */
        public fun forModel(contextLength: Int?, maxOutput: Int?, tunedOutput: Int? = null): ContextBudget {
            if (contextLength == null) return Default
            val reply = tunedOutput ?: minOf(maxOutput ?: OUTPUT_RESERVE, OUTPUT_RESERVE)
            val room = (contextLength.toLong() - reply - SETUP_ALLOWANCE).coerceAtLeast(0) * CHARS_PER_TOKEN
            val whole = Default.window + Default.memory
            if (room >= whole) return Default
            val window = (room * Default.window / whole).toInt().coerceAtLeast(MIN_WINDOW)
            val memory = (room - window).coerceAtLeast(0).toInt()
            return ContextBudget(window, memory)
        }

        /** Tokens kept for a reply when the player set no cap: a beat, and reasoning before it. */
        public const val OUTPUT_RESERVE: Int = 4_096

        /** Tokens for what comes beside the story: the instructions, the setup and every card. */
        public const val SETUP_ALLOWANCE: Int = 3_000

        /** A cautious count: English prose runs closer to four characters a token, other languages fewer. */
        private const val CHARS_PER_TOKEN = 3L

        /** Room for a turn and its answer, whatever the model: the scene at hand cannot go. */
        private const val MIN_WINDOW = 2_000
    }
}
