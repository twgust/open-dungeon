package dev.opendungeon.core.database.play

import kotlinx.serialization.Serializable

/**
 * What a beat is in a story told by its cast, stored in one JSON column beside it: always read and written whole,
 * never queried into. [by] is `narrator`, `player`, or a cast member's id under [person]; [act] and each roll's
 * result are their domain names; [scene] holds the ids of the cast who were there.
 */
@Serializable
public data class CueColumns(
    val by: String,
    val person: String? = null,
    val act: String,
    val scene: List<String> = emptyList(),
    val rolls: List<RollColumns> = emptyList(),
)

/** One roll: whose attempt, as [CueColumns.by] and [CueColumns.person] say it, `null` for nobody's, and how it went. */
@Serializable
public data class RollColumns(val by: String? = null, val person: String? = null, val result: String)

/** Who of the cast the player put in the scene for the next turn, stored whole as JSON. */
@Serializable
public data class SceneColumns(val people: List<String>)
