package dev.opendungeon.data.backup

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Staging

// A story told by its cast, as the archive writes it: each beat's cue and the story's staging.

internal fun Cue.toBody(): CueBody = CueBody(
    by = by.archiveName,
    person = (by as? Actor.Person)?.id?.value,
    act = act.archiveName,
    scene = scene.map { it.value }.sorted(),
    rolls = rolls.map { RollBody(it.by?.archiveName, (it.by as? Actor.Person)?.id?.value, it.result.archiveName) },
)

/** The cue this body holds, or `null` when it cannot be read as one: a damaged cue never fails a story. */
internal fun CueBody.toCue(): Cue? {
    val actor = actorOf(by, person) ?: return null
    val act = Act.entries.firstOrNull { it.archiveName == act } ?: return null
    val rolls = rolls.map { roll ->
        val result = Roll.Result.entries.firstOrNull { it.archiveName == roll.result } ?: return null
        val rolledBy = roll.by?.let { actorOf(it, roll.person) ?: return null }
        runCatching { Roll(rolledBy, result) }.getOrNull() ?: return null
    }
    return runCatching { Cue(actor, act, scene.mapTo(LinkedHashSet(), ::CharacterId), rolls) }.getOrNull()
}

internal val Staging.archiveName: String?
    get() = when (this) {
        Staging.Narrator -> null
        Staging.Ensemble -> ENSEMBLE
        Staging.Authored -> AUTHORED
    }

/** No staging, or one this version does not know, reads as the narrator's. */
internal fun stagingOf(name: String?): Staging = when (name) {
    ENSEMBLE -> Staging.Ensemble
    AUTHORED -> Staging.Authored
    else -> Staging.Narrator
}

private const val ENSEMBLE = "ensemble"
private const val AUTHORED = "authored"
private const val NARRATOR = "narrator"
private const val PLAYER = "player"
private const val PERSON = "person"

private val Actor.archiveName: String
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

private val Act.archiveName: String get() = name.lowercase()

private val Roll.Result.archiveName: String get() = name.lowercase()
