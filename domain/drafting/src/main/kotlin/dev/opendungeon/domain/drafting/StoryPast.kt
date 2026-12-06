package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Passage

/**
 * The story before the last action, as a beat is sent it: as many of the latest actions as fit, word for word, and,
 * for what is older, the lines of the story's chronicle that tell it. A line is sent only once every beat it tells is
 * older than the actions sent, so nothing is told twice.
 */
internal class StoryPast private constructor(
    /** The "Story Summary:" section; `null` when no line is sent. */
    val summary: String?,
    /** The "Recent Story:" section; `null` when no action is sent. */
    val history: String?,
) {
    companion object {
        /**
         * The past of a beat whose earlier actions are [actions], oldest first, the text of the story's first
         * [actions] beats of [beats], within [room] tokens. [passages] are the chronicle's, current and in story order.
         *
         * Actions go back from the newest one by one, never skipping one to fit an older, while they and the summary
         * that would then be sent, up to [summaryShare], both fit. The summary then takes what is left, up to its
         * share, its newest lines first.
         */
        fun fit(
            actions: List<String>,
            passages: List<Passage>,
            beats: List<Beat>,
            room: Int,
            summaryShare: Int,
        ): StoryPast {
            val at = beats.withIndex().associate { (index, beat) -> beat.id to index }
            val told = passages
                .filter { passage -> passage.beats.all { (at[it] ?: Int.MAX_VALUE) < actions.size } }
                .map { passage -> Told(passage.beats.maxOf(at::getValue), passage.lines) }
            val costs = actions.map { ContextRules.tokens(it) + DefaultAssembleContext.SEPARATOR_TOKENS }

            fun summaryFor(start: Int, cap: Int) = Summary.of(told.filter { it.last < start }, cap)

            var kept = 0
            var historyCost = 0
            while (kept < actions.size) {
                val cost = historyCost + costs[actions.size - kept - 1] + (if (kept == 0) HEADER else 0)
                if (cost + summaryFor(start = actions.size - kept - 1, cap = 0).needs(summaryShare) > room) break
                historyCost = cost
                kept++
            }
            val start = actions.size - kept
            val summary = summaryFor(start, minOf(summaryShare, room - historyCost).coerceAtLeast(0))
            val history = actions.subList(start, actions.size).takeIf { it.isNotEmpty() }
                ?.joinToString("\n\n", prefix = "$RECENT_STORY\n")
            return StoryPast(summary.text, history)
        }

        /** The tokens a section's header costs, with the separator after it. */
        private val HEADER = ContextRules.tokens(RECENT_STORY) + DefaultAssembleContext.SEPARATOR_TOKENS

        const val RECENT_STORY = "Recent Story:"
        const val STORY_SUMMARY = "Story Summary:"
    }

    /** The lines a passage tells, by the index of its newest beat. */
    private class Told(val last: Int, val lines: List<String>)

    /** The lines that fit a cap, the newest kept when not all do. */
    private class Summary(val text: String?, private val whole: Int) {

        /** The tokens the summary takes: all its lines, as far as [share] allows. */
        fun needs(share: Int): Int = minOf(whole, share)

        companion object {
            fun of(told: List<Told>, cap: Int): Summary {
                val lines = told.flatMap(Told::lines).map { "- $it" }
                if (lines.isEmpty()) return Summary(null, 0)
                val header = ContextRules.tokens(STORY_SUMMARY) + DefaultAssembleContext.SEPARATOR_TOKENS
                val whole = header + lines.sumOf { ContextRules.tokens(it) + DefaultAssembleContext.SEPARATOR_TOKENS }
                var left = cap - header
                val kept = ArrayDeque<String>()
                for (line in lines.asReversed()) {
                    val cost = ContextRules.tokens(line) + DefaultAssembleContext.SEPARATOR_TOKENS
                    if (cost > left) break
                    left -= cost
                    kept.addFirst(line)
                }
                val text = kept.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$STORY_SUMMARY\n")
                return Summary(text, whole)
            }
        }
    }
}
