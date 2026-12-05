package dev.opendungeon.domain.drafting.ensemble

/** The numbers that shape a turn told by the cast, in one place to tune after play. */
internal object EnsembleRules {
    const val PERCENT: Int = 100

    /** The fewest and most moves in a turn, an outcome included, while anyone of the cast is in the scene. */
    const val MIN_MOVES: Int = 3
    const val MAX_MOVES: Int = 4

    /** How often a turn that did not open on an outcome ends on one, resolving its own attempts at once. */
    const val CLOSING_OUTCOME_PERCENT: Int = 50

    /** How an attempt goes: success below the first, partly below the second, else failure. */
    const val SUCCESS_BELOW: Int = 40
    const val PARTIAL_BELOW: Int = 75

    /** How often something from outside the scene breaks in with an outcome. */
    const val INTERRUPTION_PERCENT: Int = 15

    /** How many of the cast are put in the scene when nothing says who is there yet, and from how many latest beats. */
    const val SEEDED_SCENE: Int = 3
    const val SEED_FROM_BEATS: Int = 4

    /** The most of the story, in tokens, a move is written from: a short window, the latest beats whole. */
    const val HISTORY_TOKENS: Int = 2_500

    /** How few and how many words each move runs to, ended as it streams past the most. */
    const val SAY_MIN_WORDS: Int = 4
    const val SAY_MAX_WORDS: Int = 30
    const val DO_MIN_WORDS: Int = 8
    const val DO_MAX_WORDS: Int = 40
    const val OUTCOME_MIN_WORDS: Int = 20
    const val OUTCOME_MAX_WORDS: Int = 70

    /** A token cap on each move, sent only to a model not reasoning, which would spend it thinking. */
    const val SAY_TOKENS: Int = 90
    const val DO_TOKENS: Int = 110
    const val OUTCOME_TOKENS: Int = 170

    /** How many of a character's own latest actions their next move is shown as done already. */
    const val OWN_ACTIONS: Int = 3
}
