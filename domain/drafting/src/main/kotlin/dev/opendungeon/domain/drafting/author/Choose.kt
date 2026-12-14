package dev.opendungeon.domain.drafting.author

import dev.opendungeon.domain.drafting.ensemble.Chance

/**
 * Which idea a beat tells. The editor's verdicts decide what may be told; chance decides which of that is.
 *
 * An idea may be told when it is grounded, in character and leaves "you" free. Among those, each is drawn with a
 * weight of its surprise times its hindsight, squared: the best are the likeliest, but never certain, so the beat
 * written again tells another idea that passed, not the same one in other words. When none passes, the beat tells the
 * best grounded idea, else the best of all: a story is never left without its next beat.
 */
internal object Choose {

    fun of(ideas: List<IdeaPayload>, verdicts: List<VerdictPayload>, chance: Chance): IdeaPayload {
        require(ideas.isNotEmpty()) { "There is an idea to choose" }
        val judged = ideas.mapIndexed { index, idea -> Judged(idea, verdicts.lastOrNull { it.idea == index + 1 }) }
        val passing = judged.filter(Judged::passes)
        if (passing.isEmpty()) {
            return (judged.filter(Judged::grounded).ifEmpty { judged }).maxBy(Judged::score).idea
        }
        val weights = passing.map { it.score * it.score }
        var roll = chance.below(weights.sum())
        return passing[weights.indexOfFirst { weight -> (roll < weight).also { roll -= weight } }].idea
    }

    /** An idea with its verdict; an idea the editor skipped passes nothing and scores least. */
    private class Judged(val idea: IdeaPayload, verdict: VerdictPayload?) {
        val grounded: Boolean = verdict?.grounded == true
        val passes: Boolean = verdict != null && verdict.grounded && verdict.inCharacter && verdict.leavesYouFree
        val score: Int = verdict?.let { bounded(it.surprise) * bounded(it.hindsight) } ?: 1

        private fun bounded(score: Int) = score.coerceIn(AuthorRules.LOWEST_SCORE, AuthorRules.HIGHEST_SCORE)
    }
}
