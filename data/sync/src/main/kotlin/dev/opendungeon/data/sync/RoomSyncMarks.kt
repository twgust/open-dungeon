package dev.opendungeon.data.sync

import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import dev.opendungeon.core.database.sync.SyncMarkDao
import dev.opendungeon.core.database.sync.SyncMarkEntity
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.SyncMarks
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** The marks in the app's database, beside the stories they mark. */
@Inject
@ContributesBinding(AppScope::class)
public class RoomSyncMarks(private val dao: SyncMarkDao) : SyncMarks {
    override suspend fun all(): Outcome<Map<StoryId, String>, StorageError> = storage {
        dao.all().associate { StoryId(it.storyId) to it.hash }
    }

    override suspend fun mark(story: StoryId, hash: String): Outcome<Unit, StorageError> = storage {
        dao.put(SyncMarkEntity(story.value, hash))
    }

    override suspend fun forget(story: StoryId): Outcome<Unit, StorageError> = storage { dao.forget(story.value) }

    override suspend fun clear(): Outcome<Unit, StorageError> = storage { dao.clear() }

    /**
     * Runs one database call and folds SQLite's failures into a [StorageError]. Only SQLite's own exceptions are
     * caught: anything else Room throws, such as a missing migration, is a bug.
     */
    private inline fun <T> storage(block: () -> T): Outcome<T, StorageError> = try {
        Outcome.Success(block())
    } catch (_: SQLiteFullException) {
        Outcome.Failure(StorageError.Full)
    } catch (e: SQLiteException) {
        Outcome.Failure(StorageError.Failed(e))
    }
}
