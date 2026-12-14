package dev.opendungeon.domain.drafting.author

import dev.opendungeon.domain.drafting.ensemble.Chance

/**
 * Something the story has established, that a beat is imagined from. Code draws them, not a model: a model asked what
 * matters most picks the same thing every time, and a draw makes each telling of the beat grow from somewhere else.
 */
internal sealed interface Seed {
    /** What the author is handed, in one line. */
    val text: String

    /** Whether the latest beats already used it. */
    val recent: Boolean

    data class Someone(val person: PersonPayload) : Seed {
        override val text: String
            get() = "${person.name}, who wants ${person.wants.lowercaseFirst()}, " +
                "and right now: ${person.doing.lowercaseFirst()}"
        override val recent: Boolean get() = person.recent
    }

    data class Tension(val thread: ThreadPayload) : Seed {
        override val text: String get() = "${thread.tension} (the player has ${thread.playerStance.lowercaseFirst()})"
        override val recent: Boolean get() = thread.recent
    }

    data class Planted(val detail: DetailPayload) : Seed {
        override val text: String get() = detail.detail
        override val recent: Boolean get() = detail.recent
    }
}

internal object Seeds {

    /** Everything in [situation] a beat could grow from. */
    fun of(situation: SituationPayload): List<Seed> =
        situation.people.map(Seed::Someone) + situation.threads.map(Seed::Tension) +
            situation.planted.map(Seed::Planted)

    /**
     * Up to [count] different seeds of [situation], drawn by [chance], each dormant one [AuthorRules.DORMANT_WEIGHT]
     * times as likely as a recent one. Empty only when the situation holds nothing to grow from.
     */
    fun draw(situation: SituationPayload, chance: Chance, count: Int = AuthorRules.SEEDS): List<Seed> {
        val pool = of(situation).toMutableList()
        val drawn = mutableListOf<Seed>()
        while (drawn.size < count && pool.isNotEmpty()) {
            val weights = pool.map { if (it.recent) AuthorRules.RECENT_WEIGHT else AuthorRules.DORMANT_WEIGHT }
            var roll = chance.below(weights.sum())
            val at = weights.indexOfFirst { weight -> (roll < weight).also { roll -= weight } }
            drawn += pool.removeAt(at)
        }
        return drawn
    }
}

private fun String.lowercaseFirst(): String = replaceFirstChar(Char::lowercaseChar)
