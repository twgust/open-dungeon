package dev.opendungeon.feature.library.ui

import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.domain.sync.SyncError
import dev.opendungeon.feature.library.domain.LibraryFailure
import dev.opendungeon.feature.library.domain.LibraryState

/** What the library renders: the library's own state, and whether its stories sync, already decided. */
data class LibraryUiState(val library: LibraryState, val sync: SyncUi = SyncUi())

/** Whether the stories can sync and as whom, and whether a sync is under way. */
data class SyncUi(val account: SyncAccount = SyncAccount.NotSetUp, val syncing: Boolean = false)

/** Everything the player does in the library, said as it happened. */
sealed interface LibraryIntent {
    data class Open(val story: StoryId) : LibraryIntent

    data object NewStory : LibraryIntent

    /** The pen on a story. */
    data class Edit(val story: StoryId) : LibraryIntent

    data class TypeTitle(val text: String) : LibraryIntent

    data object SaveTitle : LibraryIntent

    data object CancelEdit : LibraryIntent

    data class Delete(val story: StoryId) : LibraryIntent

    data object Undo : LibraryIntent

    /** Back every story up: the player picks where. */
    data object BackUp : LibraryIntent

    /** The player picked [location] to back up to. */
    data class BackUpTo(val location: String) : LibraryIntent

    /** Bring stories back from a backup: the player picks which. */
    data object Restore : LibraryIntent

    data class RestoreFrom(val location: String) : LibraryIntent

    /** The library is on screen again, as it opens or on the way back from a story: a sync is due. */
    data object Shown : LibraryIntent

    /** Sync with a Google account: the player picks which. */
    data object SignIn : LibraryIntent

    /** The system gave [token] for the account the player picked. */
    data class SignInWith(val token: String) : LibraryIntent

    data object SyncNow : LibraryIntent

    data object SignOut : LibraryIntent
}

sealed interface LibraryEffect {
    data class OpenStory(val story: StoryId) : LibraryEffect

    data object StartStory : LibraryEffect

    /** Something the player did could not be kept; the screen already shows it taken back. */
    data class ShowFailure(val failure: LibraryFailure) : LibraryEffect

    /** Ask the system where to write a backup, suggesting [name]. */
    data class ChooseBackupFile(val name: String) : LibraryEffect

    /** Ask the system which backup to restore. */
    data object ChooseBackupToRestore : LibraryEffect

    data class ShowBackup(val outcome: BackupNotice) : LibraryEffect

    /** Ask the system which Google account to sync with. */
    data object ChooseGoogleAccount : LibraryEffect

    data class ShowSync(val outcome: SyncNotice) : LibraryEffect
}

/** How a sync, or signing in, went, to tell the player. */
sealed interface SyncNotice {
    data class Synced(val synced: dev.opendungeon.domain.sync.Synced) : SyncNotice

    data class Failed(val error: SyncError) : SyncNotice
}

/** How a backup or a restore went, to tell the player. */
sealed interface BackupNotice {
    data class BackedUp(val stories: Int) : BackupNotice

    data class Restored(val restored: dev.opendungeon.domain.backup.Restored) : BackupNotice

    data class Failed(val error: BackupError) : BackupNotice
}
