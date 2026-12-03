package dev.opendungeon.data.story

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.story.SeedLedger
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.first
import java.io.IOException

/**
 * Keeps which seeds were planted in a Preferences DataStore of its own, apart from the stories: a story deleted and
 * emptied from the trash leaves no row behind, and this is what remembers it was planted once.
 *
 * Singleton because DataStore allows only one instance per file.
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class DataStoreSeedLedger internal constructor(private val store: DataStore<Preferences>) : SeedLedger {

    @Inject
    public constructor(context: Context) : this(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile(FILE_NAME) },
    )

    override suspend fun planted(): Outcome<Set<StoryId>, StorageError> = stored {
        store.data.first()[PLANTED].orEmpty().mapTo(HashSet(), ::StoryId)
    }

    override suspend fun markPlanted(id: StoryId): Outcome<Unit, StorageError> = stored {
        store.edit { it[PLANTED] = it[PLANTED].orEmpty() + id.value }
    }.map { }

    /** Runs [work] on the file; a file the device cannot read or write fails it. */
    private inline fun <T> stored(work: () -> T): Outcome<T, StorageError> = try {
        Outcome.Success(work())
    } catch (cause: IOException) {
        Outcome.Failure(StorageError.Failed(cause))
    }

    private companion object {
        const val FILE_NAME = "story_seeds"
        val PLANTED = stringSetPreferencesKey("planted")
    }
}
