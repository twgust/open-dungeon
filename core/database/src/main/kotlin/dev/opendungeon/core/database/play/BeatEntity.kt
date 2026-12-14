package dev.opendungeon.core.database.play

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** One beat of a story, at [position] from the first. Removed with its story. */
@Entity(
    tableName = "story_beat",
    foreignKeys = [
        ForeignKey(
            entity = StoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["story_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["story_id", "position"])],
)
public data class BeatEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "story_id") val storyId: String,
    val position: Int,
    val kind: String,
    val text: String,
    /** How a turn is meant; `null` for other beats and for turns from before modes, which were all done. */
    @ColumnInfo(defaultValue = "NULL") val mode: String? = null,
    /** Every version of a beat written more than once, in the order written; `null` for a beat written once. */
    @ColumnInfo(defaultValue = "NULL") val takes: List<String>? = null,
    /** What writing every version cost in USD, as a plain decimal; `null` when nothing was charged or said. */
    @ColumnInfo(defaultValue = "NULL") val cost: String? = null,
    /** How each version was told, part by part, for those whose telling was recorded; `null` for none. */
    @ColumnInfo(defaultValue = "NULL") val tellings: List<TellingColumns>? = null,
    /** What the beat is in a story told by its cast: whose move, who perceived it; `null` for any other beat. */
    @ColumnInfo(defaultValue = "NULL") val cue: CueColumns? = null,
    /** The player's direction the beat was written under; `null` for none. */
    @ColumnInfo(defaultValue = "NULL") val guide: String? = null,
)
