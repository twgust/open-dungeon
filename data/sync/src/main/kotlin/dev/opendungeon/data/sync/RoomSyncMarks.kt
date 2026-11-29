package dev.opendungeon.data.sync

import dev.opendungeon.core.database.orWhenUnreadable
import dev.opendungeon.core.database.roomStorage
import dev.opendungeon.core.database.sync.SyncMarkDao
import dev.opendungeon.core.database.sync.SyncMarkEntity
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.SyncMarks
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** The marks in the app's database, beside the stories they mark. */
@Inject
@ContributesBinding(AppScope::class)
public class RoomSyncMarks(private val dao: SyncMarkDao) : SyncMarks {
    override suspend fun all(): Outcome<Map<StoryId, String>, StorageError> = roomStorage {
        dao.all().associate { StoryId(it.storyId) to it.hash }
    }

    override suspend fun mark(story: StoryId, hash: String): Outcome<Unit, StorageError> = roomStorage {
        dao.put(SyncMarkEntity(story.value, hash))
    }

    override suspend fun forget(story: StoryId): Outcome<Unit, StorageError> = roomStorage { dao.forget(story.value) }

    override suspend fun clear(): Outcome<Unit, StorageError> = roomStorage { dao.clear() }
}
