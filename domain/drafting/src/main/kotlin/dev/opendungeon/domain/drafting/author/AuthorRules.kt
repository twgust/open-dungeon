package dev.opendungeon.domain.drafting.author

/** The numbers an authored beat is planned by, in one place to tune after play. */
internal object AuthorRules {

    /** How many established things a beat is imagined from, each by its own request. */
    const val SEEDS: Int = 4

    /** How many ideas each seed's request gives. */
    const val IDEAS_PER_SEED: Int = 2

    /** How many obvious developments the reader names, for the author to steer clear of. */
    const val EXPECTED: Int = 5

    /**
     * How much likelier a dormant seed is drawn than one the latest beats already used: a story that keeps reaching
     * for what it just touched turns in circles, and a thing set up long ago and left is what pays off.
     */
    const val DORMANT_WEIGHT: Int = 2
    const val RECENT_WEIGHT: Int = 1

    /** Surprise and hindsight are judged from 1 to 5. */
    const val LOWEST_SCORE: Int = 1
    const val HIGHEST_SCORE: Int = 5

    /** The tokens of story the planners read word for word, the newest first; older story reaches them as chronicle. */
    const val PLANNING_HISTORY_TOKENS: Int = 3_000

    /** The tokens of story the narrator reads word for word: enough to carry the voice on, not to plan from. */
    const val TELLING_HISTORY_TOKENS: Int = 1_500

    /** The most the narrator's cards may take: only those the plan or the latest beats name come in. */
    const val TELLING_CARD_TOKENS: Int = 1_500

    /** The reasoning effort the reader and the editor think at, where a model offers it. */
    const val CONSIDERED_EFFORT: String = "high"
}
