package dev.opendungeon.feature.library.ui

import app.cash.turbine.test
import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.domain.sync.Synced
import dev.opendungeon.feature.library.domain.KeeperNotice
import dev.opendungeon.feature.library.domain.KeeperState
import dev.opendungeon.feature.library.domain.Library
import dev.opendungeon.feature.library.domain.LibraryFailure
import dev.opendungeon.feature.library.domain.LibraryState
import dev.opendungeon.feature.library.domain.StoryKeeper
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

    /** Records the verbs it is called with, and lets a test push state and notices. */
    private class RecordingKeeper : StoryKeeper {
        val calls = mutableListOf<String>()
        override val state = MutableStateFlow(KeeperState())
        val noticeChannel = Channel<KeeperNotice>(Channel.UNLIMITED)
        override val notices: Flow<KeeperNotice> = noticeChannel.receiveAsFlow()

        override fun shown() = record("shown")

        override fun syncNow() = record("syncNow")

        override fun signIn(credential: AccountCredential) = record("signIn(${credential.value})")

        override fun signOut() = record("signOut")

        override fun backupName(): String = "open-dungeon-2026-11-29.json"

        override fun backUp(location: String) = record("backUp($location)")

        override fun restore(location: String) = record("restore($location)")

        private fun record(call: String) {
            calls += call
        }
    }

    private val keeper = RecordingKeeper()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = LibraryViewModel(
        Library.Factory { _: CoroutineScope -> library },
        StoryKeeper.Factory { _: CoroutineScope -> keeper },
    )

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
        assertEquals(emptyList(), keeper.calls)
    }

    @Test
    fun `backing up and restoring ask the system where, then hand the keeper the file`() = runTest {
        val viewModel = viewModel()

        viewModel.effects.test {
            viewModel.onIntent(LibraryIntent.BackUp)
            assertEquals(LibraryEffect.ChooseBackupFile("open-dungeon-2026-11-29.json"), awaitItem())
            viewModel.onIntent(LibraryIntent.BackUpTo("doc://a"))
            viewModel.onIntent(LibraryIntent.Restore)
            assertEquals(LibraryEffect.ChooseBackupToRestore, awaitItem())
            viewModel.onIntent(LibraryIntent.RestoreFrom("doc://b"))
        }
        assertEquals(listOf("backUp(doc://a)", "restore(doc://b)"), keeper.calls)
    }

    @Test
    fun `signing in asks the system for an account, then hands the keeper its credential`() = runTest {
        val viewModel = viewModel()

        viewModel.effects.test {
            viewModel.onIntent(LibraryIntent.SignIn)
            assertEquals(LibraryEffect.ChooseAccount, awaitItem())
        }
        listOf(
            LibraryIntent.SignInWith(AccountCredential("token")),
            LibraryIntent.Shown,
            LibraryIntent.SyncNow,
            LibraryIntent.SignOut,
        ).forEach(viewModel::onIntent)

        assertEquals(listOf("signIn(token)", "shown", "syncNow", "signOut"), keeper.calls)
    }

    @Test
    fun `the keeper's state is the screen's, and its notices go out as effects`() = runTest {
        val viewModel = viewModel()
        val signedIn = KeeperState(SyncAccount.SignedIn(CloudUser("me", null)), syncing = true)

        keeper.state.value = signedIn
        assertEquals(signedIn, viewModel.state.value.sync)

        viewModel.effects.test {
            keeper.noticeChannel.send(KeeperNotice.Sync.Done(Synced(brought = 1)))
            assertEquals(LibraryEffect.ShowSync(KeeperNotice.Sync.Done(Synced(brought = 1))), awaitItem())
            keeper.noticeChannel.send(KeeperNotice.Backup.BackedUp(3))
            assertEquals(LibraryEffect.ShowBackup(KeeperNotice.Backup.BackedUp(3)), awaitItem())
        }
    }
}
