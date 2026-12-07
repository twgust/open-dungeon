package dev.opendungeon.data.models

import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import dev.opendungeon.core.database.model.ChosenModelEntity
import dev.opendungeon.core.database.model.ModelTuningEntity
import dev.opendungeon.core.database.model.SetupDao
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.Tuning
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** A database that cannot be read or written fails no screen that follows the setup. */
@RunWith(RobolectricTestRunner::class)
class UnreadableSetupTest {

    /** Every read fails as a broken disk does, every write as a full one. */
    private class BrokenSetupDao : SetupDao {
        override fun observeChosen(): Flow<String?> = unreadable()

        override fun observeSummary(): Flow<String?> = unreadable()

        override suspend fun deleteSummary() = throw SQLiteFullException()

        override fun observeTuning(modelId: String): Flow<ModelTuningEntity?> = unreadable()

        override suspend fun upsertChosen(chosen: ChosenModelEntity) = throw SQLiteFullException()

        override suspend fun upsertTuning(tuning: ModelTuningEntity) = throw SQLiteFullException()

        private fun <T> unreadable(): Flow<T> = flow { throw SQLiteDiskIOException("disk I/O error") }
    }

    private val repository = DefaultModelSetupRepository(BrokenSetupDao())
    private val hermes = ModelId("nous/hermes-4-405b")

    @Test
    fun `reads offer no choice and no tuning`() = runTest {
        assertEquals(listOf(null), repository.chosenModel.toList())
        assertEquals(listOf(null), repository.summaryModel.toList())
        assertEquals(listOf(Tuning.Untouched), repository.tuning(hermes).toList())
    }

    @Test
    fun `writes say the disk is full`() = runTest {
        val full = Outcome.Failure(DataError.Storage(StorageError.Full))
        assertEquals(full, repository.choose(hermes))
        assertEquals(full, repository.chooseSummary(hermes))
        assertEquals(full, repository.chooseSummary(null))
        assertEquals(full, repository.saveTuning(hermes, Tuning.Untouched))
    }
}
