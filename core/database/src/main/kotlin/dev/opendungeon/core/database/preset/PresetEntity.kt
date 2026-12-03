package dev.opendungeon.core.database.preset

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One of the player's own presets for a part of a story. The app's own presets are never stored. */
@Entity(tableName = "preset", indices = [Index("part")])
public data class PresetEntity(
    @PrimaryKey val id: String,
    val part: String,
    val name: String,
    val text: String,
    /** When it was made, in epoch milliseconds: the menu lists the oldest first. */
    @ColumnInfo(name = "created_at") val createdAt: Long,
)
