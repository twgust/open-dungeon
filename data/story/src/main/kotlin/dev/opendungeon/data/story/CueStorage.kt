package dev.opendungeon.data.story

import dev.opendungeon.core.database.play.CueColumns
import dev.opendungeon.core.database.play.RollColumns
import dev.opendungeon.core.database.play.SceneColumns
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Staging

// How a story told by its cast is stored: each beat's cue, the story's staging, and the scene set for its next turn.

internal fun Cue.columns(): CueColumns = CueColumns(
    by = by.storageName,
    person = (by as? Actor.Person)?.id?.value,
    act = act.storageName,
    scene = scene.map { it.value }.sorted(),
    rolls = rolls.map { roll ->
        RollColumns(
            by = roll.by?.storageName,
            person = (roll.by as? Actor.Person)?.id?.value,
            result = roll.result.storageName,
        )
    },
)

/** The cue these columns hold, or `null` when they cannot be read as one, so a damaged cue never fails the story. */
internal fun CueColumns.toCue(): Cue? {
    val actor = actorOf(by, person) ?: return null
    val act = Act.entries.firstOrNull { it.storageName == act } ?: return null
    val rolls = rolls.map { roll ->
        val result = Roll.Result.entries.firstOrNull { it.storageName == roll.result } ?: return null
        val rolledBy = roll.by?.let { actorOf(it, roll.person) ?: return null }
        runCatching { Roll(rolledBy, result) }.getOrNull() ?: return null
    }
    return runCatching { Cue(actor, act, scene.mapTo(LinkedHashSet(), ::CharacterId), rolls) }.getOrNull()
}

internal fun Set<CharacterId>.sceneColumns(): SceneColumns = SceneColumns(map { it.value }.sorted())

internal fun SceneColumns.toScene(): Set<CharacterId> = people.mapTo(LinkedHashSet(), ::CharacterId)

internal val Staging.storageName: String?
    get() = when (this) {
        Staging.Narrator -> null
        Staging.Ensemble -> ENSEMBLE
        Staging.Authored -> AUTHORED
    }

/** No staging, or one this version does not know, reads as the narrator: what every story was before the cast told any. */
internal fun stagingOf(stored: String?): Staging = when (stored) {
    ENSEMBLE -> Staging.Ensemble
    AUTHORED -> Staging.Authored
    else -> Staging.Narrator
}

private const val ENSEMBLE = "ensemble"
private const val AUTHORED = "authored"
private const val NARRATOR = "narrator"
private const val PLAYER = "player"
private const val PERSON = "person"

private val Actor.storageName: String
    get() = when (this) {
        Actor.Narrator -> NARRATOR
        Actor.Player -> PLAYER
        is Actor.Person -> PERSON
    }

private fun actorOf(by: String, person: String?): Actor? = when (by) {
    NARRATOR -> Actor.Narrator
    PLAYER -> Actor.Player
    PERSON -> person?.takeIf(String::isNotBlank)?.let { Actor.Person(CharacterId(it)) }
    else -> null
}

private val Act.storageName: String get() = name.lowercase()

private val Roll.Result.storageName: String get() = name.lowercase()
