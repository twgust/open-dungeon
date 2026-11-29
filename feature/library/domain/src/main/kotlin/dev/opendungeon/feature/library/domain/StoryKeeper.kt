package dev.opendungeon.feature.library.domain

import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.domain.sync.SyncError
import dev.opendungeon.domain.sync.Synced
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Keeping the player's stories beyond the phone: backing them up to a file and restoring from one, and syncing with
 * their cloud account. Callers say what the player did; the keeper decides whether it runs and what follows. Verbs
 * that mean nothing now are ignored: one sync runs at a time, and one backup or restore.
 *
 * How the account is picked, what the cloud is and how a backup is laid out are behind the repositories this rests
 * on; nothing here or in a caller changes with them.
 */
public interface StoryKeeper {

    public val state: StateFlow<KeeperState>

    /** How each backup, restore, sync and sign-in went, for the player to be told. */
    public val notices: Flow<KeeperNotice>

    /**
     * The library is on screen, as it opens or on the way back from a story: a sync is due, if signed in. A sync the
     * library runs of itself tells only what it changed or why it failed.
     */
    public fun shown()

    /** Syncs now, as the player asked, and always tells how it went. Ignored unless signed in. */
    public fun syncNow()

    /** Signs in as the account [credential] proves, then syncs, and always tells how it went. */
    public fun signIn(credential: AccountCredential)

    /** Signs out. The stories on the phone stay. */
    public fun signOut()

    /** A name to suggest for a new backup file: dated, so backups made on different days sit side by side. */
    public fun backupName(): String

    /** Backs every story up to [location], a file the player picked. */
    public fun backUp(location: String)

    /** Brings the stories in the backup at [location] onto the phone, leaving any it already has as they are. */
    public fun restore(location: String)

    /** Makes a keeper whose work lives as long as [scope], typically a screen's. */
    public fun interface Factory {
        public fun create(scope: CoroutineScope): StoryKeeper
    }
}

/** Whether the stories can sync and as whom, and whether a sync is under way. */
public data class KeeperState(val account: SyncAccount = SyncAccount.NotSetUp, val syncing: Boolean = false)

/** Something that happened to the stories' keeping, to tell the player. */
public sealed interface KeeperNotice {
    /** How a sync, or signing in or out, went. */
    public sealed interface Sync : KeeperNotice {
        public data class Done(val synced: Synced) : Sync

        public data class Failed(val error: SyncError) : Sync
    }

    /** How a backup or a restore went. */
    public sealed interface Backup : KeeperNotice {
        public data class BackedUp(val stories: Int) : Backup

        public data class Restored(val restored: dev.opendungeon.domain.backup.Restored) : Backup

        public data class Failed(val error: BackupError) : Backup
    }
}
