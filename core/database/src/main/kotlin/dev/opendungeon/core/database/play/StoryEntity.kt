package dev.opendungeon.core.database.play

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A begun story's choices and what the player is writing on it. Its people and its beats live in their own tables.
 */
@Entity(tableName = "story", indices = [Index("updated_at")])
public data class StoryEntity(
    @PrimaryKey val id: String,
    /** `null` until the story is named. Written only by renaming or naming, never by a save. */
    val title: String?,
    /** The AI instructions, as the player wrote or picked them; empty for none. */
    @ColumnInfo(defaultValue = "") val instructions: String,
    /** The plot essentials, as the player wrote them; empty for none. */
    @ColumnInfo(defaultValue = "") val essentials: String,
    @ColumnInfo(name = "limit_desire") val limitDesire: String,
    @ColumnInfo(name = "limit_violence") val limitViolence: String,
    @ColumnInfo(name = "limit_note") val limitNote: String?,
    val guide: String?,
    @ColumnInfo(name = "unsent_turn") val unsentTurn: String,
    /** How the next turn is meant; `null` reads as done, as every turn was before modes. */
    @ColumnInfo(name = "unsent_mode", defaultValue = "NULL") val unsentMode: String? = null,
    /** How long beats run; `null` for the default. */
    @ColumnInfo(name = "style_length", defaultValue = "NULL") val styleLength: String? = null,
    /** The most tokens the narrator is sent for a beat; `null` for the default. */
    @ColumnInfo(name = "style_context", defaultValue = "NULL") val styleContext: Int? = null,
    /** Who writes the beats, a narrator or the cast move by move; `null` for the narrator. */
    @ColumnInfo(name = "style_staging", defaultValue = "NULL") val styleStaging: String? = null,
    /** Who of the cast the player put in the scene for the next turn; `null` to carry on as the beats left it. */
    @ColumnInfo(name = "unsent_scene", defaultValue = "NULL") val unsentScene: SceneColumns? = null,
    /** The model the story is written with; `null` for the model chosen for every story. Written only apart. */
    @ColumnInfo(name = "model_id", defaultValue = "NULL") val modelId: String? = null,
    /** The player's standing note to the narrator; `null` when there is none. */
    @ColumnInfo(name = "author_note", defaultValue = "NULL") val authorNote: String? = null,
    /** What writing in play has cost in USD, as a plain decimal; `null` before anything did. */
    @ColumnInfo(defaultValue = "NULL") val spent: String? = null,
    /** The beat after which the instructions, essentials or limits were last revised; `null` while never. */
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
 * What a save writes of a story's row: everything that changes in play, and nothing else. Its title and model are
 * written apart, so a save can never undo a rename made meanwhile.
 */
public data class StoryProgress(
    val id: String,
    val instructions: String,
    val essentials: String,
    @ColumnInfo(name = "limit_desire") val limitDesire: String,
    @ColumnInfo(name = "limit_violence") val limitViolence: String,
    @ColumnInfo(name = "limit_note") val limitNote: String?,
    @ColumnInfo(name = "revised_after") val revisedAfter: String?,
    val guide: String?,
    @ColumnInfo(name = "unsent_turn") val unsentTurn: String,
    @ColumnInfo(name = "unsent_mode") val unsentMode: String?,
    @ColumnInfo(name = "style_length") val styleLength: String?,
    @ColumnInfo(name = "style_context") val styleContext: Int?,
    @ColumnInfo(name = "style_staging") val styleStaging: String?,
    @ColumnInfo(name = "unsent_scene") val unsentScene: SceneColumns?,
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
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)
