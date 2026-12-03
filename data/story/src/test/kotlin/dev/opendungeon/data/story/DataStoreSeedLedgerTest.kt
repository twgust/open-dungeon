package dev.opendungeon.data.story

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals

class DataStoreSeedLedgerTest {

    @TempDir
    lateinit var folder: File

    private val file get() = File(folder, "story_seeds.preferences_pb")

    /** A ledger over the file, living as long as [job]: one run of the app. */
    private fun TestScope.ledger(job: Job) = DataStoreSeedLedger(
        PreferenceDataStoreFactory.create(scope = CoroutineScope(backgroundScope.coroutineContext + job)) { file },
    )

    @Test
    fun `nothing is planted on a fresh phone`() = runTest {
        assertEquals(Outcome.Success(emptySet()), ledger(Job()).planted())
    }

    @Test
    fun `a planted seed is remembered, once, after the app restarts`() = runTest {
        val first = Job()
        ledger(first).run {
            markPlanted(StoryId("a"))
            markPlanted(StoryId("b"))
            markPlanted(StoryId("a"))
        }
        first.cancelAndJoin()

        assertEquals(Outcome.Success(setOf(StoryId("a"), StoryId("b"))), ledger(Job()).planted())
    }
}
