package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.story.StoryStyle

/**
 * How much one beat may tell, everything in it together: the narration and every line anyone speaks, however many
 * calls write them. The player's length is a ceiling on what they read, not a hint, so a beat is shaped three ways:
 *
 * - each prompt asks for [words] or fewer, comfortably under the ceiling, so a model mostly ends on its own;
 * - a request that cannot spend its tokens on reasoning carries a [ceiling] for what is left of the beat, so a model
 *   that runs on stops at the provider, priced, rather than after it wrote twice what anyone will read;
 * - whatever still runs past [tokens] is cut back to its last whole sentence that fits, never mid-sentence.
 *
 * Tokens are counted from the text the player reads, at [CHARS_PER_TOKEN]; marks and cues the reader never sees do
 * not count against them.
 */
internal class BeatBudget private constructor(
    /** The ceiling, in tokens, of what the player reads of one beat. */
    val tokens: Int,
) {
    /** Characters of readable text the ceiling holds. */
    val chars: Int get() = tokens * CHARS_PER_TOKEN

    /** Words a prompt asks the whole beat to run to: fewer than the ceiling holds. */
    val words: Int get() = wordsIn(tokens)

    /** Tokens the ceiling still holds once [told] characters of the beat are written. Never below nothing. */
    fun tokensLeft(told: Int): Int = (tokens - tokensIn(told)).coerceAtLeast(0)

    /** Words to ask for of what the ceiling still holds once [told] characters are written. */
    fun wordsLeft(told: Int): Int = wordsIn(tokensLeft(told))

    /** Whether [told] characters already reach the ceiling. */
    fun isSpent(told: Int): Boolean = told >= chars

    companion object {
        /** A cautious count for English prose: it errs towards shorter beats, the side the player asked for. */
        const val CHARS_PER_TOKEN: Int = 4

        private const val SHORT = 100
        private const val MEDIUM = 200
        private const val LONG = 300

        /** Prompts ask for this share of the ceiling, so a model's sense of "about N words" fits under it. */
        private const val ASK_PERCENT = 70
        private const val PERCENT = 100

        /** English runs about three words for every four tokens. */
        private const val WORDS_PER_FOUR_TOKENS = 3
        private const val FOUR_TOKENS = 4

        /** A provider's cap runs past what is left by a quarter, so a model ends its sentence before it is stopped. */
        private const val OVERRUN_DIVISOR = 4

        /** Tokens for what a reader never sees: cues, private marks, and a closing quote. */
        private const val MARKUP_TOKENS = 32

        /** The ceilings the player chooses between: about a paragraph, two, and three short ones. */
        fun of(length: StoryStyle.Length): BeatBudget = BeatBudget(
            when (length) {
                StoryStyle.Length.Short -> SHORT
                StoryStyle.Length.Medium -> MEDIUM
                StoryStyle.Length.Long -> LONG
            },
        )

        /**
         * [model]'s tuning for a request that may write [tokensLeft] more readable tokens of a beat. A model that does
         * not reason gets a `max_tokens` of that, with room for its marks and a sentence to finish on, or the player's
         * own cap when it is lower. A model that may reason keeps its tuning: reasoning shares that limit, and a low
         * one leaves it nothing to answer with (https://openrouter.ai/docs/guides/best-practices/reasoning-tokens.md).
         */
        fun ceiling(model: DraftingModel, tokensLeft: Int): Tuning {
            if (!isBounded(model)) return model.tuning
            val room = tokensLeft + tokensLeft / OVERRUN_DIVISOR + MARKUP_TOKENS
            val cap = model.tuning.maxTokens?.let { minOf(it, room) } ?: room
            return model.tuning.copy(maxTokens = cap)
        }

        /**
         * Whether [model]'s requests carry a [ceiling], so one that runs past the beat soon stops by itself and says
         * what it cost: reading on to its end takes a moment. One that may reason has no such limit, and is cut off.
         */
        fun isBounded(model: DraftingModel): Boolean = !model.mayReason()

        /** Words to ask for of [tokens] readable tokens: fewer than they hold, with room for a model's estimate. */
        fun wordsIn(tokens: Int): Int = tokens * ASK_PERCENT / PERCENT * WORDS_PER_FOUR_TOKENS / FOUR_TOKENS

        private fun tokensIn(chars: Int): Int = (chars + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN

        /** Whether [DraftingModel.tuning] leaves [DraftingModel.model] room to reason before it answers. */
        private fun DraftingModel.mayReason(): Boolean {
            val support = model.reasoning ?: return false
            return when (tuning.reasoning) {
                Reasoning.Off -> support.mandatory
                null -> support.mandatory || support.enabledByDefault
                is Reasoning.On, is Reasoning.Budget -> true
            }
        }
    }
}

/** Cutting text back to whole sentences. */
internal object Sentences {

    /** A sentence's end: its mark, any closing quotes or brackets, then a space or the end of the text. */
    private val END = Regex("""[.!?…][”’"')\]]*(?=\s|$)""")

    /**
     * [text] up to its last whole sentence within [chars] characters, outside any open quote, so a line is never left
     * hanging inside someone's words. When not even the first sentence fits, the first whole one, slightly over: one
     * sentence past the ceiling reads better than a beat cut mid-sentence. `null` when [text] holds no whole sentence.
     */
    fun within(text: String, chars: Int): String? {
        var first: Int? = null
        var last: Int? = null
        for (end in END.findAll(text)) {
            val stop = end.range.last + 1
            if (!quotesClosed(text, stop)) continue
            if (first == null) first = stop
            if (stop <= chars) last = stop else break
        }
        return (last ?: first)?.let { text.substring(0, it).trim() }
    }

    /** Whether every quote opened before [end] in [text] is closed by then. */
    private fun quotesClosed(text: String, end: Int): Boolean {
        var straight = 0
        var curly = 0
        for (i in 0 until end) {
            when (text[i]) {
                '"' -> straight++
                '“' -> curly++
                '”' -> curly--
            }
        }
        return straight % 2 == 0 && curly <= 0
    }
}
