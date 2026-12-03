package dev.opendungeon.core.database.preset

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
public interface PresetDao {
    @Query("SELECT * FROM preset WHERE part = :part ORDER BY created_at, id")
    public fun of(part: String): Flow<List<PresetEntity>>

    @Query("SELECT * FROM preset WHERE id = :id")
    public suspend fun get(id: String): PresetEntity?

    @Upsert
    public suspend fun upsert(preset: PresetEntity)

    @Query("DELETE FROM preset WHERE id = :id")
    public suspend fun delete(id: String)
}
