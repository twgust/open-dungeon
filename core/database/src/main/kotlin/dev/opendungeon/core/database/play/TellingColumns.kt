package dev.opendungeon.core.database.play

import kotlinx.serialization.Serializable

/**
 * How one version of a beat was told, part by part, stored in one JSON column beside the beat with every other
 * version's: always read and written whole, never queried into.
 */
@Serializable
public data class TellingColumns(val parts: List<ToldColumns>)

/**
 * One part of a telling. [heardBy] is `null` for everyone in the scene, else the ids of those who alone perceived it,
 * empty for the player's character alone. [speaker] is a person's id, [unnamed] the name of someone without one.
 */
@Serializable
public data class ToldColumns(
    val text: String,
    val heardBy: List<String>? = null,
    val speaker: String? = null,
    val unnamed: String? = null,
    val paragraph: Boolean = false,
)
