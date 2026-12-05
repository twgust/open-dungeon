package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.TurnMode

/**
 * The attempts an outcome resolves: every action, the player's or the cast's, since the last beat that resolved any.
 * An outcome resolves, and so does a narrator's beat or the opening from before moves were recorded, which told
 * whatever came before it. The planner rolls for them in this order, and the narrator is told them in it.
 */
internal object Attempts {

    /** The beats of attempts after the last beat of [beats] that resolved any, in order. */
    fun since(beats: List<Beat>): List<Beat> = beats.takeLastWhile { !it.resolves() }.filter { it.by() != null }

    /** Who made the attempt [beat] is, or `null` when it is no attempt. */
    fun Beat.by(): Actor? {
        val cue = cue
        return when {
            cue != null -> cue.by.takeIf { cue.act == Act.Do }
            kind == Beat.Kind.Turn && mode == TurnMode.Do -> Actor.Player
            else -> null
        }
    }

    private fun Beat.resolves(): Boolean = cue?.act == Act.Outcome || (cue == null && kind != Beat.Kind.Turn)
}
