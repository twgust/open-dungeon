package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.drafting.ensemble.EnsembleNames
import dev.opendungeon.domain.drafting.ensemble.Scene
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode

// The rules of a turn told by the cast that play keeps, apart from the session that applies them.

/** Whether the story's cast tells it, one short move at a time. */
internal val Story.ensemble: Boolean get() = style.staging == Staging.Ensemble

/**
 * The player's typed turn as a beat. Told by the cast, it records itself as the player's move, perceived by who is in
 * the scene, which then needs no setting apart from the beats any more.
 */
internal fun Story.turnBeat(id: BeatId): Beat {
    val beat = unsent.asBeat(id)
    return if (ensemble) beat.copy(cue = Cue(Actor.Player, Act.of(beat.mode), Scene.next(this))) else beat
}

/**
 * Whether sending the typed turn waits for more before the cast moves: an action, told by the cast, is its own move,
 * and a line said may follow it before the turn is over.
 */
internal fun Story.sendWaitsForLine(): Boolean = ensemble && unsent.mode == TurnMode.Do && unsent.turn.isNotBlank()

/** Whether the player's action was just sent, so a line may follow before the cast moves. */
internal fun Story.lineMayFollow(): Boolean {
    val cue = beats.last().cue ?: return false
    return ensemble && cue.by == Actor.Player && cue.act == Act.Do
}

/** The cast and who of them is in the scene for the next turn, while the cast tells the story; `null` otherwise. */
internal fun Story.sceneOf(): List<ScenePerson>? {
    if (!ensemble) return null
    val here = Scene.next(this)
    return setup.cast.map { ScenePerson(it.id, EnsembleNames.of(it), it.id in here) }
}

/** The scene for the next turn with [person] moved in or out of it. */
internal fun Story.withSceneToggled(person: CharacterId): Story {
    if (setup.cast.none { it.id == person }) return this
    val here = Scene.next(this)
    val scene = if (person in here) here - person else here + person
    return copy(unsent = unsent.copy(scene = scene))
}
