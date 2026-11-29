package dev.opendungeon.core.database.sync

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * The hash a story had when it was last in step with the cloud. Kept apart from the story, with no key to it, since a
 * story taken off the phone still needs its mark: that is how a sync knows to take it off the cloud too.
 */
@Entity(tableName = "sync_mark")
public data class SyncMarkEntity(
    @PrimaryKey @ColumnInfo(name = "story_id") val storyId: String,
    val hash: String,
)
