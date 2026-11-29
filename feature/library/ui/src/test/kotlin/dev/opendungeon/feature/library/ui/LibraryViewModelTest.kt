package dev.opendungeon.feature.library.ui

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.backup.BackUpStories
import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.domain.backup.Restored
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.domain.sync.SyncError
import dev.opendungeon.domain.sync.SyncStories
import dev.opendungeon.domain.sync.Synced
import dev.opendungeon.feature.library.domain.Library
import dev.opendungeon.feature.library.domain.LibraryFailure
import dev.opendungeon.feature.library.domain.LibraryState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    /** Records the verbs it is called with, and lets a test push state and failures. */
    private class RecordingLibrary : Library {
        val calls = mutableListOf<String>()
        override val state = MutableStateFlow(LibraryState())
        val failureChannel = Channel<LibraryFailure>(Channel.UNLIMITED)
        override val failures: Flow<LibraryFailure> = failureChannel.receiveAsFlow()

        override fun edit(story: StoryId) = record("edit(${story.value})")

        override fun typeTitle(text: String) = record("typeTitle($text)")

        override fun saveTitle() = record("saveTitle")

        override fun cancelEdit() = record("cancelEdit")

        override fun delete(story: StoryId) = record("delete(${story.value})")

        override fun undoDelete() = record("undoDelete")

        private fun record(call: String) {
            calls += call
        }
    }

    private val library = RecordingLibrary()

    /** Answers with [backedUp] and [restored], and records each location it was given. */
    private class RecordingBackups : BackUpStories {
        val calls = mutableListOf<String>()
        var backedUp: Outcome<Int, BackupError> = Outcome.Success(3)
        var restored: Outcome<Restored, BackupError> = Outcome.Success(Restored(2, 1, 0))
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun backUp(location: String): Outcome<Int, BackupError> {
            calls += "backUp($location)"
            gate?.await()
            return backedUp
        }

        override suspend fun restore(location: String): Outcome<Restored, BackupError> {
            calls += "restore($location)"
            return restored
        }
    }

    private val backups = RecordingBackups()

    /** Answers each sync with [synced], and records what it was asked. */
    private class RecordingSync : SyncStories {
        val calls = mutableListOf<String>()
        override val account = MutableStateFlow<SyncAccount>(SyncAccount.NotSetUp)
        var synced: Outcome<Synced, SyncError> = Outcome.Success(Synced())

        override suspend fun signIn(googleIdToken: String): Outcome<CloudUser, SyncError> {
            calls += "signIn($googleIdToken)"
            return Outcome.Success(CloudUser("me", "me@example.com").also { account.value = SyncAccount.SignedIn(it) })
        }

        override suspend fun signOut() {
            calls += "signOut"
            account.value = SyncAccount.SignedOut
        }

        override suspend fun sync(): Outcome<Synced, SyncError> {
            calls += "sync"
            return synced
        }
    }

    private val syncs = RecordingSync()

    /** Noon UTC on the 29th: the same day in every time zone the test might run in, give or take one. */
    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-11-29T12:00:00Z")
    }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = LibraryViewModel(Library.Factory { _: CoroutineScope -> library }, backups, syncs, clock)

    @Test
    fun `intents reach the library as verbs, one each`() {
        val viewModel = viewModel()

        listOf(
            LibraryIntent.Edit(StoryId("salt")),
            LibraryIntent.TypeTitle("Brine"),
            LibraryIntent.SaveTitle,
            LibraryIntent.CancelEdit,
            LibraryIntent.Delete(StoryId("snow")),
            LibraryIntent.Undo,
        ).forEach(viewModel::onIntent)

        assertEquals(
            listOf("edit(salt)", "typeTitle(Brine)", "saveTitle", "cancelEdit", "delete(snow)", "undoDelete"),
            library.calls,
        )
    }

    @Test
    fun `the library's state is the screen's state`() {
        val viewModel = viewModel()
        val loaded = LibraryState(loading = false, undo = StoryId("salt"))

        library.state.value = loaded

        assertEquals(LibraryUiState(loaded), viewModel.state.value)
    }

    @Test
    fun `opening, starting and failures go out as effects, and touch no verb`() = runTest {
        val viewModel = viewModel()

        viewModel.effects.test {
            viewModel.onIntent(LibraryIntent.Open(StoryId("salt")))
            assertEquals(LibraryEffect.OpenStory(StoryId("salt")), awaitItem())
            viewModel.onIntent(LibraryIntent.NewStory)
            assertEquals(LibraryEffect.StartStory, awaitItem())
            library.failureChannel.send(LibraryFailure.Delete(StorageError.Full))
            assertEquals(LibraryEffect.ShowFailure(LibraryFailure.Delete(StorageError.Full)), awaitItem())
        }
        assertEquals(emptyList(), library.calls)
    }

    @Test
    fun `backing up asks where, then backs up there and tells how it went`() = runTest {
        val viewModel = viewModel()

        viewModel.effects.test {
            viewModel.onIntent(LibraryIntent.BackUp)
            val asked = assertIs<LibraryEffect.ChooseBackupFile>(awaitItem())
            assertTrue(asked.name.startsWith("open-dungeon-2026-11-") && asked.name.endsWith(".json"))
            viewModel.onIntent(LibraryIntent.BackUpTo("doc://a"))
            assertEquals(LibraryEffect.ShowBackup(BackupNotice.BackedUp(3)), awaitItem())

            backups.backedUp = Outcome.Failure(BackupError.NothingToBackUp)
            viewModel.onIntent(LibraryIntent.BackUpTo("doc://b"))
            assertEquals(LibraryEffect.ShowBackup(BackupNotice.Failed(BackupError.NothingToBackUp)), awaitItem())
        }
        assertEquals(listOf("backUp(doc://a)", "backUp(doc://b)"), backups.calls)
    }

    @Test
    fun `restoring asks which, then restores it and tells how it went`() = runTest {
        val viewModel = viewModel()

        viewModel.effects.test {
            viewModel.onIntent(LibraryIntent.Restore)
            assertEquals(LibraryEffect.ChooseBackupToRestore, awaitItem())
            viewModel.onIntent(LibraryIntent.RestoreFrom("doc://a"))
            assertEquals(LibraryEffect.ShowBackup(BackupNotice.Restored(Restored(2, 1, 0))), awaitItem())
        }
        assertEquals(listOf("restore(doc://a)"), backups.calls)
    }

    @Test
    fun `a second backup while one runs is ignored`() = runTest {
        val viewModel = viewModel()
        backups.gate = CompletableDeferred()

        viewModel.onIntent(LibraryIntent.BackUpTo("doc://a"))
        viewModel.onIntent(LibraryIntent.RestoreFrom("doc://a"))

        assertEquals(listOf("backUp(doc://a)"), backups.calls)
    }

    @Test
    fun `the library syncs of itself when shown while signed in, and says so only when something changed`() = runTest {
        val viewModel = viewModel()
        viewModel.effects.test {
            syncs.account.value = SyncAccount.SignedOut
            viewModel.onIntent(LibraryIntent.Shown)
            assertEquals(emptyList(), syncs.calls, "Signed out, nothing syncs")

            syncs.account.value = SyncAccount.SignedIn(CloudUser("me", null))
            viewModel.onIntent(LibraryIntent.Shown)
            assertEquals(listOf("sync"), syncs.calls)
            expectNoEvents()

            syncs.synced = Outcome.Success(Synced(brought = 1))
            viewModel.onIntent(LibraryIntent.Shown)
            assertEquals(LibraryEffect.ShowSync(SyncNotice.Synced(Synced(brought = 1))), awaitItem())
            assertEquals(false, viewModel.state.value.sync.syncing)
        }
    }

    @Test
    fun `signing in asks the system for an account, then signs in with it and syncs`() = runTest {
        val viewModel = viewModel()
        syncs.account.value = SyncAccount.SignedOut
        viewModel.effects.test {
            viewModel.onIntent(LibraryIntent.SignIn)
            assertEquals(LibraryEffect.ChooseGoogleAccount, awaitItem())

            viewModel.onIntent(LibraryIntent.SignInWith("token"))
            assertEquals(LibraryEffect.ShowSync(SyncNotice.Synced(Synced())), awaitItem(), "Asked for, it always says")
            assertEquals(listOf("signIn(token)", "sync"), syncs.calls)
            assertIs<SyncAccount.SignedIn>(viewModel.state.value.sync.account)

            syncs.synced = Outcome.Failure(SyncError.Cloud(IllegalStateException("offline")))
            viewModel.onIntent(LibraryIntent.SyncNow)
            assertIs<SyncNotice.Failed>(assertIs<LibraryEffect.ShowSync>(awaitItem()).outcome)

            viewModel.onIntent(LibraryIntent.SignOut)
            assertEquals(SyncAccount.SignedOut, viewModel.state.value.sync.account)
        }
    }
}
