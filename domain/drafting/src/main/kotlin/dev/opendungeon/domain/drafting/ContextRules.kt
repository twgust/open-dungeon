package dev.opendungeon.domain.drafting

/**
 * The numbers that shape a narrator's request, mirrored from AI Dungeon so a story plays alike in both. What AI
 * Dungeon documents is followed as written; what it leaves unsaid is a best reading, kept here to change once the two
 * are compared side by side.
 */
internal object ContextRules {
    /** Tokens are counted as AI Dungeon counts them, a token for every four characters, whatever the model. */
    const val CHARS_PER_TOKEN: Int = 4

    /** The most of the context the parts sent every beat may take, in percent; past it they are cut. */
    const val REQUIRED_PERCENT: Int = 70

    /** The share of what is left that story cards may take, in percent. */
    const val CARDS_PERCENT: Int = 25

    /**
     * The most of what is left that the story summary may take, in percent: the share AI Dungeon gives its Memory Bank,
     * which the summary stands in for here. The summary only ever tells what the story sent word for word leaves out.
     */
    const val SUMMARY_PERCENT: Int = 25

    /** The share of what is left that the story itself takes when it does not take the cards' slack, in percent. */
    const val HISTORY_PERCENT: Int = 75

    /**
     * Whether the story takes the room the cards leave unused. AI Dungeon does not say; it does say most of the
     * context should be story, so it does until a comparison says otherwise.
     */
    const val HISTORY_TAKES_SLACK: Boolean = true

    /** How many of the latest actions are read for card triggers while the cards have little room. */
    const val SCAN_ACTIONS: Int = 4

    /** Past this many tokens for cards, the scan reads an action for every [SCAN_TOKENS_PER_ACTION] of them. */
    const val SCAN_WIDENS_ABOVE: Int = 500
    const val SCAN_TOKENS_PER_ACTION: Int = 100

    /** Words a phone screen holds in the app's reading serif, as a screenshot of play shows it: what lengths go by. */
    const val WORDS_PER_SCREEN: Int = 150

    /** Words in a hundred tokens of English prose. */
    const val WORDS_PER_HUNDRED_TOKENS: Int = 75

    /** The tokens held beside the context for a beat's answer: its longest, as [window] ends it. */
    fun replyTokens(window: WordWindow): Int =
        (window.max * PERCENT + WORDS_PER_HUNDRED_TOKENS - 1) / WORDS_PER_HUNDRED_TOKENS

    const val PERCENT: Int = 100

    /** [text]'s tokens, as AI Dungeon estimates them. */
    fun tokens(text: String): Int = (text.length + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN

    /** Of [total], [percent] percent, rounded down. */
    fun share(total: Int, percent: Int): Int = total * percent / PERCENT
}
