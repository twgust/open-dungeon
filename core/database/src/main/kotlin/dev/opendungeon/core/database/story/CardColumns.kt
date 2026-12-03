package dev.opendungeon.core.database.story

import kotlinx.serialization.Serializable

/**
 * The parts of a character card that are lists of small records, properties, voice, habits and looks, and its
 * triggers. Stored
 * as one JSON column beside the card's plain columns, since they are always read and written whole.
 *
 * Rows written before version 7 have none; their age, gender, look, voice line and habit columns are read in
 * its place.
 */
@Serializable
public data class CardColumns(
    val properties: List<PropertyColumns> = emptyList(),
    val voiceExamples: List<String> = emptyList(),
    val voiceTics: List<String> = emptyList(),
    val voiceNeverSays: List<String> = emptyList(),
    val habits: List<HabitColumns> = emptyList(),
    val features: List<FeatureColumns> = emptyList(),
    /** The words that bring the card into a beat; `null` leaves it to the name. */
    val triggers: String? = null,
)

@Serializable
public data class PropertyColumns(val label: String, val value: String)

@Serializable
public data class HabitColumns(val behaviour: String, val trigger: String? = null)

@Serializable
public data class FeatureColumns(val text: String, val pinned: Boolean = false)
