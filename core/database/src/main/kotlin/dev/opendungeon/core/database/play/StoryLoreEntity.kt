package dev.opendungeon.core.database.play

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * A lore card of a begun story: a place, a thing, a group or a piece of lore, at [position] among the story's
 * cards. Removed with its story. Keyed within its story, as people are.
 */
@Entity(
    tableName = "story_lore",
    primaryKeys = ["story_id", "id"],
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
public data class StoryLoreEntity(
    val id: String,
    @ColumnInfo(name = "story_id") val storyId: String,
    val position: Int,
    val kind: String,
    val name: String,
    val description: String?,
    /** The words that bring the card into a beat; `null` leaves it to its name. */
    @ColumnInfo(defaultValue = "NULL") val triggers: String? = null,
)
