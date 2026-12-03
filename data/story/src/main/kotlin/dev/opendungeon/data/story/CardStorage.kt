package dev.opendungeon.data.story

import dev.opendungeon.core.database.story.CardColumns
import dev.opendungeon.core.database.story.FeatureColumns
import dev.opendungeon.core.database.story.HabitColumns
import dev.opendungeon.core.database.story.PropertyColumns
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Voice

/*
 * A card is stored the same way for drafts and for begun stories: its plain lines as columns, and its lists of
 * small records as one JSON column. Rows from before that column read their old single-line columns instead.
 */

internal fun Character.toCardColumns(): CardColumns = CardColumns(
    properties = properties.map { PropertyColumns(it.label, it.value) },
    voiceExamples = voice.examples,
    voiceTics = voice.tics,
    voiceNeverSays = voice.neverSays,
    habits = habits.map { HabitColumns(it.behaviour, it.trigger) },
    features = features.map { FeatureColumns(it.text, it.pinned) },
    triggers = triggers,
)

/** The old single-line columns, as a row from before the card column holds them. */
internal data class LegacyCardLines(
    val age: String?,
    val gender: String?,
    val appearance: String?,
    val voiceLine: String?,
    val habit: String?,
)

/**
 * The card's lists, from [card] when the row has it and from [legacy] when it predates it. A blank or repeated
 * label, or a blank item, is skipped rather than fail the whole story: storage is read leniently.
 */
internal fun Character.withStoredLists(card: CardColumns?, legacy: LegacyCardLines): Character {
    val lists = card ?: legacy.toCardColumns()
    val properties = lists.properties
        .filter { it.label.isNotBlank() && it.value.isNotBlank() }
        .distinctBy { Property.keyOf(it.label) }
        .map { Property(it.label, it.value) }
    return copy(
        properties = properties,
        voice = Voice(
            style = voice.style,
            examples = lists.voiceExamples.filter(String::isNotBlank),
            tics = lists.voiceTics.filter(String::isNotBlank),
            neverSays = lists.voiceNeverSays.filter(String::isNotBlank),
        ),
        habits = lists.habits.filter { it.behaviour.isNotBlank() }.map { Habit(it.behaviour, it.trigger) },
        features = lists.features.filter { it.text.isNotBlank() }.map { Feature(it.text, it.pinned) },
        triggers = lists.triggers?.let(LoreCard::triggers),
    )
}

private fun LegacyCardLines.toCardColumns() = CardColumns(
    properties = listOfNotNull(
        age?.let { PropertyColumns(Property.AGE, it) },
        gender?.let { PropertyColumns(Property.GENDER, it) },
    ),
    voiceExamples = listOfNotNull(voiceLine),
    habits = listOfNotNull(habit?.let { HabitColumns(it) }),
    features = listOfNotNull(appearance?.let { FeatureColumns(it) }),
)
