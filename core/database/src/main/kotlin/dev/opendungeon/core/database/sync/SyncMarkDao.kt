package dev.opendungeon.core.database.sync

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

@Dao
public interface SyncMarkDao {
    @Query("SELECT * FROM sync_mark")
    public suspend fun all(): List<SyncMarkEntity>

    @Upsert
    public suspend fun put(mark: SyncMarkEntity)

    @Query("DELETE FROM sync_mark WHERE story_id = :storyId")
    public suspend fun forget(storyId: String)

    @Query("DELETE FROM sync_mark")
    public suspend fun clear()
}
