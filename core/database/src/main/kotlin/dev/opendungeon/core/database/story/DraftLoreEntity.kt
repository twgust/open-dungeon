package dev.opendungeon.core.database.story

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** A lore card of a draft, at [position] among its cards. Removed with its draft. */
@Entity(
    tableName = "draft_lore",
    primaryKeys = ["draft_id", "id"],
    foreignKeys = [
        ForeignKey(
            entity = StoryDraftEntity::class,
            parentColumns = ["id"],
            childColumns = ["draft_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("draft_id")],
)
public data class DraftLoreEntity(
    val id: String,
    @ColumnInfo(name = "draft_id") val draftId: String,
    val position: Int,
    val kind: String,
    val name: String,
    val description: String?,
    /** The words that bring the card into a beat; `null` leaves it to its name. */
    @ColumnInfo(defaultValue = "NULL") val triggers: String? = null,
)
