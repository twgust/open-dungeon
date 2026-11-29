package dev.opendungeon.core.database.ledger

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
public interface LedgerDao {

    @Query("SELECT * FROM ledger_op WHERE story_id = :storyId ORDER BY sequence")
    public fun log(storyId: String): Flow<List<LedgerOpEntity>>

    /** Fails on an op already written, so an op is never in a log twice. */
    @Insert
    public suspend fun append(ops: List<LedgerOpEntity>)

    @Query("DELETE FROM ledger_op WHERE story_id = :storyId AND scraped_from = :beatId")
    public suspend fun forget(storyId: String, beatId: String)

    /** What the scraper read of [beatId] goes and [ops] take its place, in one transaction. */
    @Transaction
    public suspend fun reread(storyId: String, beatId: String, ops: List<LedgerOpEntity>) {
        forget(storyId, beatId)
        append(ops)
    }

    @Query("DELETE FROM ledger_op WHERE story_id = :storyId")
    public suspend fun clear(storyId: String)

    /** [storyId]'s whole log goes and [ops] take its place, in one transaction. */
    @Transaction
    public suspend fun replace(storyId: String, ops: List<LedgerOpEntity>) {
        clear(storyId)
        append(ops)
    }

    @Transaction
    public suspend fun forgetAll(storyId: String, beatIds: Set<String>) {
        beatIds.forEach { forget(storyId, it) }
    }
}
