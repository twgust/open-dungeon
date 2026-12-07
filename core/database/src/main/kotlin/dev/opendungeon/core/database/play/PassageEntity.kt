package dev.opendungeon.core.database.play

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A passage of a story's chronicle: the lines one stretch of its beats added. Removed with its story. Its order is the
 * order of the beats it tells, so it keeps no position of its own.
 */
@Entity(
    tableName = "story_passage",
    foreignKeys = [
        ForeignKey(
            entity = StoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["story_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("story_id")],
)
public data class PassageEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "story_id") val storyId: String,
    /** The events, oldest first; empty when nothing in its beats changed the story. */
    val lines: List<String>,
    /** The ids of the beats it tells, in story order. */
    val beats: List<String>,
    /** What those beats read when it was written. */
    val fingerprint: String,
    /** Whether it folds many passages' lines into one. */
    val arc: Boolean,
    /** Whether the player wrote its lines as they stand. */
    val kept: Boolean,
)

/** A change to a story's chronicle: [put] written in place of the passages with their ids, or added; [remove] deleted. */
public data class PassageEdit(val put: List<PassageEntity>, val remove: List<String>)
