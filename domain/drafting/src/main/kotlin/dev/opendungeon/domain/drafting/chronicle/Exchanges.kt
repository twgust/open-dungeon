package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.story.Beat

/**
 * A story cut into exchanges, the stretches a chronicle is read in: the player's turns and what was written after
 * them, up to the next turn.
 */
internal object Exchanges {

    /**
     * The exchanges of [beats] that are settled, oldest first: those the player has moved on from. One ends at a beat a
     * model wrote, the opening or a narration, once a turn follows it; a run of narrations with no turn between ends
     * every [MAX_BEATS] beats, so a story told on without turns is read as it goes. The latest exchange is never
     * settled: its last beat may still be written again or taken back.
     */
    fun settled(beats: List<Beat>): List<List<Beat>> {
        val exchanges = mutableListOf<List<Beat>>()
        var current = mutableListOf<Beat>()
        beats.forEachIndexed { index, beat ->
            current += beat
            val next = beats.getOrNull(index + 1) ?: return@forEachIndexed
            val written = beat.kind != Beat.Kind.Turn
            if (written && (next.kind == Beat.Kind.Turn || current.size >= MAX_BEATS)) {
                exchanges += current
                current = mutableListOf()
            }
        }
        return exchanges
    }

    /** The most beats one exchange holds when the story goes on without the player's turns. */
    const val MAX_BEATS: Int = 6
}
