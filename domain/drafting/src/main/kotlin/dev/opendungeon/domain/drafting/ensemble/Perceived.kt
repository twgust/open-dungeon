package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.TurnMode

/**
 * Who perceived which beat, as the beats themselves recorded it. A move records who was in the scene; a beat from
 * before moves were recorded (the opening, a narrator's beat, an older turn) was perceived by everyone. A thought is
 * the player's character's alone, whenever it was had.
 */
internal object Perceived {

    /** Of [beats], those [person] perceived, in order. */
    fun by(person: CharacterId, beats: List<Beat>): List<Beat> = beats.filter { beat ->
        val cue = beat.cue
        if (cue == null) !beat.isThought() else cue.perceivedBy(person)
    }

    /** Of [beats], those anyone could know of: all but the player's character's thoughts. */
    fun byNarrator(beats: List<Beat>): List<Beat> = beats.filterNot { it.isThought() }

    private fun Beat.isThought(): Boolean =
        cue?.act == Act.Think || (cue == null && kind == Beat.Kind.Turn && mode == TurnMode.Think)
}
