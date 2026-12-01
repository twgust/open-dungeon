package dev.opendungeon.feature.library.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.backup.BackUpStories
import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.domain.backup.Restored
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.domain.sync.SyncError
import dev.opendungeon.domain.sync.SyncStories
import dev.opendungeon.domain.sync.Synced
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultStoryKeeperTest {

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

    /** Answers each sync with [synced], and records what it was asked. */
    private class RecordingSync : SyncStories {
        val calls = mutableListOf<String>()
        override val account = MutableStateFlow<SyncAccount>(SyncAccount.SignedOut)
        var synced: Outcome<Synced, SyncError> = Outcome.Success(Synced())
        var signedOut: Outcome<Unit, SyncError> = Outcome.Success(Unit)
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun signIn(credential: AccountCredential): Outcome<CloudUser, SyncError> {
            calls += "signIn(${credential.value})"
            return Outcome.Success(CloudUser("me", "me@example.com").also { account.value = SyncAccount.SignedIn(it) })
        }

        override suspend fun signOut(): Outcome<Unit, SyncError> {
            calls += "signOut"
            account.value = SyncAccount.SignedOut
            return signedOut
        }

        override suspend fun sync(): Outcome<Synced, SyncError> {
            calls += "sync"
            gate?.await()
            return synced
        }
    }

    private val backups = RecordingBackups()
    private val syncs = RecordingSync()

    /** Noon UTC on the 29th. */
    private val clock = object : Clock {
        override fun now(): Instant = Instant.parse("2026-11-29T12:00:00Z")
    }

    private fun TestScope.keeper(): StoryKeeper =
        DefaultStoryKeeper(backgroundScope, backups, syncs, { Outcome.Success(Unit) }, clock, ZoneOffset.UTC)

    private fun test(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `a backup is named for the day it is made`() = test {
        assertEquals("open-dungeon-2026-11-29.json", keeper().backupName())
    }

    @Test
    fun `backing up and restoring tell how they went`() = test {
        val keeper = keeper()
        keeper.notices.test {
            keeper.backUp("doc://a")
            assertEquals(KeeperNotice.Backup.BackedUp(3), awaitItem())

            backups.backedUp = Outcome.Failure(BackupError.NothingToBackUp)
            keeper.backUp("doc://b")
            assertEquals(KeeperNotice.Backup.Failed(BackupError.NothingToBackUp), awaitItem())

            keeper.restore("doc://c")
            assertEquals(KeeperNotice.Backup.Restored(Restored(2, 1, 0)), awaitItem())
        }
        assertEquals(listOf("backUp(doc://a)", "backUp(doc://b)", "restore(doc://c)"), backups.calls)
    }

    @Test
    fun `a second backup or restore while one runs is ignored`() = test {
        val keeper = keeper()
        backups.gate = CompletableDeferred()

        keeper.backUp("doc://a")
        keeper.restore("doc://a")
        keeper.backUp("doc://b")

        assertEquals(listOf("backUp(doc://a)"), backups.calls)
    }

    @Test
    fun `the library syncs of itself when shown while signed in, and says so only when something changed`() = test {
        val keeper = keeper()
        keeper.notices.test {
            keeper.shown()
            assertEquals(emptyList(), syncs.calls, "Signed out, nothing syncs")

            syncs.account.value = SyncAccount.SignedIn(CloudUser("me", null))
            keeper.shown()
            assertEquals(listOf("sync"), syncs.calls)
            expectNoEvents()

            syncs.synced = Outcome.Success(Synced(brought = 1))
            keeper.shown()
            assertEquals(KeeperNotice.Sync.Done(Synced(brought = 1)), awaitItem())
            assertEquals(false, keeper.state.value.syncing)
        }
    }

    @Test
    fun `one sync runs at a time`() = test {
        val keeper = keeper()
        syncs.account.value = SyncAccount.SignedIn(CloudUser("me", null))
        syncs.gate = CompletableDeferred()

        keeper.syncNow()
        assertEquals(true, keeper.state.value.syncing)
        keeper.syncNow()
        keeper.shown()
        assertEquals(listOf("sync"), syncs.calls)

        syncs.gate?.complete(Unit)
        assertEquals(false, keeper.state.value.syncing)
    }

    @Test
    fun `signing in syncs at once and always tells how it went, as a sync asked for does`() = test {
        val keeper = keeper()
        keeper.notices.test {
            keeper.signIn(AccountCredential("token"))
            assertEquals(KeeperNotice.Sync.Done(Synced()), awaitItem(), "Asked for, it always says")
            assertEquals(listOf("signIn(token)", "sync"), syncs.calls)
            assertEquals(SyncAccount.SignedIn(CloudUser("me", "me@example.com")), keeper.state.value.account)

            val offline = SyncError.Cloud(IllegalStateException("offline"))
            syncs.synced = Outcome.Failure(offline)
            keeper.syncNow()
            assertEquals(KeeperNotice.Sync.Failed(offline), awaitItem())
        }
    }

    @Test
    fun `signing out leaves the account signed out, and tells only a failure`() = test {
        val keeper = keeper()
        syncs.account.value = SyncAccount.SignedIn(CloudUser("me", null))
        keeper.notices.test {
            keeper.signOut()
            assertEquals(SyncAccount.SignedOut, keeper.state.value.account)
            expectNoEvents()

            syncs.signedOut = Outcome.Failure(SyncError.Storage(StorageError.Full))
            keeper.signOut()
            assertEquals(KeeperNotice.Sync.Failed(SyncError.Storage(StorageError.Full)), awaitItem())
        }
    }
}
