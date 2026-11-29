package dev.opendungeon.feature.library.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.feature.library.domain.KeeperNotice
import dev.opendungeon.feature.library.domain.LibraryFailure

/** What each failure says: what did not happen, then why when the reason helps. */
@Immutable
internal class FailureMessages(
    private val rename: String,
    private val delete: String,
    private val undo: String,
    private val full: String,
) {
    fun of(failure: LibraryFailure): String {
        val what = when (failure) {
            is LibraryFailure.Rename -> rename
            is LibraryFailure.Delete -> delete
            is LibraryFailure.Undo -> undo
        }
        return when (failure.error) {
            StorageError.Full -> "$what $full"
            is StorageError.Failed -> what
        }
    }
}

@Composable
internal fun failureMessages(): FailureMessages = FailureMessages(
    rename = stringResource(R.string.library_rename_failed),
    delete = stringResource(R.string.library_delete_failed),
    undo = stringResource(R.string.library_undo_failed),
    full = stringResource(R.string.library_storage_full),
)

/** What each backup outcome says: how many stories, and for a failure, what to do about it when anything helps. */
@Immutable
internal class BackupMessages(
    private val backedUp: (Int) -> String,
    private val brought: (Int) -> String,
    private val alreadyHere: (Int) -> String,
    private val unreadable: (Int) -> String,
    private val nothing: String,
    private val file: String,
    private val notABackup: String,
    private val tooNew: String,
    private val storage: String,
    private val full: String,
) {
    fun of(notice: KeeperNotice.Backup): String = when (notice) {
        is KeeperNotice.Backup.BackedUp -> backedUp(notice.stories)
        is KeeperNotice.Backup.Restored -> listOfNotNull(
            brought(notice.restored.brought),
            notice.restored.alreadyHere.takeIf { it > 0 }?.let(alreadyHere),
            notice.restored.unreadable.takeIf { it > 0 }?.let(unreadable),
        ).joinToString(" ")
        is KeeperNotice.Backup.Failed -> when (val error = notice.error) {
            BackupError.NothingToBackUp -> nothing
            is BackupError.File -> file
            BackupError.NotABackup -> notABackup
            BackupError.TooNew -> tooNew
            is BackupError.Storage -> if (error.error == StorageError.Full) "$storage $full" else storage
        }
    }
}

@Composable
internal fun backupMessages(): BackupMessages {
    val resources = LocalResources.current
    return BackupMessages(
        backedUp = { resources.getQuantityString(R.plurals.library_backed_up, it, it) },
        brought = { resources.getQuantityString(R.plurals.library_restored, it, it) },
        alreadyHere = { resources.getQuantityString(R.plurals.library_already_here, it, it) },
        unreadable = { resources.getQuantityString(R.plurals.library_unreadable, it, it) },
        nothing = stringResource(R.string.library_backup_nothing),
        file = stringResource(R.string.library_backup_file),
        notABackup = stringResource(R.string.library_backup_not_one),
        tooNew = stringResource(R.string.library_backup_too_new),
        storage = stringResource(R.string.library_backup_storage),
        full = stringResource(R.string.library_storage_full),
    )
}
