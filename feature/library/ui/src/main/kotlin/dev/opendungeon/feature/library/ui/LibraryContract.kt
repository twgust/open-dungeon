package dev.opendungeon.feature.library.ui

import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.library.domain.KeeperNotice
import dev.opendungeon.feature.library.domain.KeeperState
import dev.opendungeon.feature.library.domain.LibraryFailure
import dev.opendungeon.feature.library.domain.LibraryState

/** What the library renders: the library's own state, and whether its stories sync, already decided. */
data class LibraryUiState(val library: LibraryState, val sync: KeeperState = KeeperState())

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

    /** Sync with the player's account: the player picks which. */
    data object SignIn : LibraryIntent

    /** The system gave [credential] for the account the player picked. */
    data class SignInWith(val credential: AccountCredential) : LibraryIntent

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

    data class ShowBackup(val outcome: KeeperNotice.Backup) : LibraryEffect

    /** Ask the system which account to sync with. */
    data object ChooseAccount : LibraryEffect

    data class ShowSync(val outcome: KeeperNotice.Sync) : LibraryEffect
}
