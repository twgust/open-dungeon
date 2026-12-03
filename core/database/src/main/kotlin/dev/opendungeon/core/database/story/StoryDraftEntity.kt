package dev.opendungeon.core.database.story

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** One draft's parts. Its people and lore cards live in their own tables. */
@Entity(tableName = "story_draft")
public data class StoryDraftEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "limit_desire") val limitDesire: String,
    @ColumnInfo(name = "limit_violence") val limitViolence: String,
    @ColumnInfo(name = "limit_note") val limitNote: String?,
    @ColumnInfo(defaultValue = "") val instructions: String,
    /** The preset the instructions were last taken from or saved as; `null` for none. */
    @ColumnInfo(name = "instructions_preset", defaultValue = "NULL") val instructionsPreset: String?,
    @ColumnInfo(name = "author_note", defaultValue = "") val authorNote: String,
    /** The preset the author's note was last taken from or saved as; `null` for none. */
    @ColumnInfo(name = "author_note_preset", defaultValue = "NULL") val authorNotePreset: String?,
    @ColumnInfo(defaultValue = "") val essentials: String,
)
