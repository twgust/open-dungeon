package dev.opendungeon.core.database.ledger

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.opendungeon.core.database.play.StoryEntity

/**
 * One op of a story's ledger log, in the order it was written ([sequence]). The op itself is [body], JSON the
 * data module owns: the log is only ever read whole, in order, so nothing queries into it.
 *
 * [scrapedFrom] is the beat a scraper read to write it, so what was read of a beat can go when the beat is
 * written again. Ops go with their story, by the cascade.
 */
@Entity(
    tableName = "ledger_op",
    foreignKeys = [
        ForeignKey(
            entity = StoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["story_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("story_id", "sequence"), Index("story_id", "scraped_from"), Index("id", unique = true)],
)
public data class LedgerOpEntity(
    @PrimaryKey(autoGenerate = true) val sequence: Long = 0,
    val id: String,
    @ColumnInfo(name = "story_id") val storyId: String,
    @ColumnInfo(name = "scraped_from") val scrapedFrom: String?,
    val body: String,
)
