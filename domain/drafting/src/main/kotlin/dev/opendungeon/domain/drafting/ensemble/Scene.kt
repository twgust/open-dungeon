package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.keys
import dev.opendungeon.domain.drafting.occurrences
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Story

/**
 * Who of the cast is in the scene for a story's next turn told by the cast. The player's character is always there
 * and never counted. Presence is never read from prose by a model: it is what the player set, else what the latest
 * move recorded, else, before any move recorded it, the cast named in the latest beats.
 */
public object Scene {

    /** The cast in the scene for [story]'s next turn, in the order the story lists them. */
    public fun next(story: Story): Set<CharacterId> {
        val cast = story.setup.cast.map { it.id }
        val chosen = story.unsent.scene ?: recorded(story) ?: seeded(story)
        return cast.filter { it in chosen }.toSet()
    }

    /** The scene the latest move recorded; `null` when no beat recorded one. */
    private fun recorded(story: Story): Set<CharacterId>? = story.beats.lastOrNull { it.cue != null }?.cue?.scene

    /**
     * The cast named in the latest beats, by the words that bring their cards in, the most recently named first, as
     * many as a scene is seeded with.
     */
    private fun seeded(story: Story): Set<CharacterId> {
        val latest = story.beats.takeLast(EnsembleRules.SEED_FROM_BEATS).map { it.text.lowercase() }
        return story.setup.cast
            .mapNotNull { person ->
                val named = latest.indexOfLast { text -> person.keys().any { text.occurrences(it) > 0 } }
                if (named < 0) null else person.id to named
            }
            .sortedByDescending { it.second }
            .take(EnsembleRules.SEEDED_SCENE)
            .map { it.first }
            .toSet()
    }
}
