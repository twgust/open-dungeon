package dev.opendungeon.core.database.play

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.opendungeon.core.database.story.PhraseColumns

/**
 * A begun story's choices and what the player is writing on it. Its people and its beats live in their own tables.
 */
@Entity(tableName = "story", indices = [Index("updated_at")])
public data class StoryEntity(
    @PrimaryKey val id: String,
    /** `null` until the story is named. Written only by renaming or naming, never by a save. */
    val title: String?,
    val genres: List<PhraseColumns>,
    @Embedded(prefix = "twist_") val twist: PhraseColumns?,
    @Embedded(prefix = "tone_") val tone: PhraseColumns?,
    @Embedded(prefix = "setting_") val setting: PhraseColumns?,
    @Embedded(prefix = "premise_") val premise: PhraseColumns?,
    @ColumnInfo(name = "limit_desire") val limitDesire: String,
    @ColumnInfo(name = "limit_violence") val limitViolence: String,
    @ColumnInfo(name = "limit_note") val limitNote: String?,
    val guide: String?,
    @ColumnInfo(name = "unsent_turn") val unsentTurn: String,
    /** How the next turn is meant; `null` reads as done, as every turn was before modes. */
    @ColumnInfo(name = "unsent_mode", defaultValue = "NULL") val unsentMode: String? = null,
    /** Whom the unsent said turn is said to alone: character ids, one per line; `null` for aloud. */
    @ColumnInfo(name = "unsent_to", defaultValue = "NULL") val unsentTo: String? = null,
    /** How beats are written: their length, how much is dialogue, the pace; `null` for the default of each. */
    @ColumnInfo(name = "style_length", defaultValue = "NULL") val styleLength: String? = null,
    @ColumnInfo(name = "style_dialogue", defaultValue = "NULL") val styleDialogue: String? = null,
    @ColumnInfo(name = "style_pace", defaultValue = "NULL") val stylePace: String? = null,
    /** The model the story is written with; `null` for the model chosen for every story. Written only apart. */
    @ColumnInfo(name = "model_id", defaultValue = "NULL") val modelId: String? = null,
    /** The player's standing note to the narrator; `null` when there is none. */
    @ColumnInfo(name = "author_note", defaultValue = "NULL") val authorNote: String? = null,
    /** What writing in play has cost in USD, as a plain decimal; `null` before anything did. */
    @ColumnInfo(defaultValue = "NULL") val spent: String? = null,
    /** The beat after which the premise, tone, setting or limits were last revised; `null` while never. */
    @ColumnInfo(name = "revised_after", defaultValue = "NULL") val revisedAfter: String? = null,
    /** The open composer's kind, or `null` when none is open; its text and beat go with it. */
    @ColumnInfo(name = "composer_kind") val composerKind: String?,
    @ColumnInfo(name = "composer_text") val composerText: String?,
    @ColumnInfo(name = "composer_beat_id") val composerBeatId: String?,
    /** When the story was last saved, in epoch milliseconds: the library lists the latest first. */
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** When the story was put in the trash, in epoch milliseconds; `null` while it is not. */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null,
)

/**
 * What a save writes of a story's row: everything that changes in play, and nothing else. Its genres and twist are
 * fixed once begun, and its title and model are written apart, so a save can never undo a rename made meanwhile.
 * The premise, tone and setting are written column by column, as their phrases are embedded in the row.
 */
public data class StoryProgress(
    val id: String,
    @ColumnInfo(name = "premise_text") val premiseText: String?,
    @ColumnInfo(name = "premise_own") val premiseOwn: Boolean?,
    @ColumnInfo(name = "tone_text") val toneText: String?,
    @ColumnInfo(name = "tone_own") val toneOwn: Boolean?,
    @ColumnInfo(name = "setting_text") val settingText: String?,
    @ColumnInfo(name = "setting_own") val settingOwn: Boolean?,
    @ColumnInfo(name = "limit_desire") val limitDesire: String,
    @ColumnInfo(name = "limit_violence") val limitViolence: String,
    @ColumnInfo(name = "limit_note") val limitNote: String?,
    @ColumnInfo(name = "revised_after") val revisedAfter: String?,
    val guide: String?,
    @ColumnInfo(name = "unsent_turn") val unsentTurn: String,
    @ColumnInfo(name = "unsent_mode") val unsentMode: String?,
    @ColumnInfo(name = "unsent_to") val unsentTo: String?,
    @ColumnInfo(name = "style_length") val styleLength: String?,
    @ColumnInfo(name = "style_dialogue") val styleDialogue: String?,
    @ColumnInfo(name = "style_pace") val stylePace: String?,
    @ColumnInfo(name = "author_note") val authorNote: String?,
    val spent: String?,
    @ColumnInfo(name = "composer_kind") val composerKind: String?,
    @ColumnInfo(name = "composer_text") val composerText: String?,
    @ColumnInfo(name = "composer_beat_id") val composerBeatId: String?,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

/** A story as the library lists it, read without its people or beats. */
public data class StoryListing(
    val id: String,
    val title: String?,
    val genres: List<PhraseColumns>,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)
