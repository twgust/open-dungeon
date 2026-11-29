package dev.opendungeon.feature.library.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.sync.SyncError
import dev.opendungeon.feature.library.domain.KeeperNotice

/** The words for how a sync went, read while composing so effects can show them later. */
internal class SyncMessages(
    private val sent: (Int) -> String,
    private val brought: (Int) -> String,
    private val removed: (Int) -> String,
    private val conflicts: (Int) -> String,
    private val unreadable: (Int) -> String,
    private val inStep: String,
    private val notSetUp: String,
    private val signedOut: String,
    private val cloud: String,
    private val storage: String,
    private val full: String,
    val noAccount: String,
    val signInFailed: String,
) {
    fun of(notice: KeeperNotice.Sync): String = when (notice) {
        is KeeperNotice.Sync.Done -> with(notice.synced) {
            listOfNotNull(
                sent.takeIf { it > 0 }?.let(this@SyncMessages.sent),
                brought.takeIf { it > 0 }?.let(this@SyncMessages.brought),
                removed.takeIf { it > 0 }?.let(this@SyncMessages.removed),
                conflicts.takeIf { it > 0 }?.let(this@SyncMessages.conflicts),
                unreadable.takeIf { it > 0 }?.let(this@SyncMessages.unreadable),
            ).joinToString(" ").ifEmpty { inStep }
        }
        is KeeperNotice.Sync.Failed -> when (val error = notice.error) {
            SyncError.NotSetUp -> notSetUp
            SyncError.SignedOut -> signedOut
            is SyncError.Cloud -> cloud
            is SyncError.Storage -> if (error.error == StorageError.Full) "$storage $full" else storage
        }
    }
}

@Composable
internal fun syncMessages(): SyncMessages {
    val resources = LocalResources.current
    return SyncMessages(
        sent = { resources.getQuantityString(R.plurals.library_sync_sent, it, it) },
        brought = { resources.getQuantityString(R.plurals.library_sync_brought, it, it) },
        removed = { resources.getQuantityString(R.plurals.library_sync_removed, it, it) },
        conflicts = { resources.getQuantityString(R.plurals.library_sync_conflicts, it, it) },
        unreadable = { resources.getQuantityString(R.plurals.library_sync_unreadable, it, it) },
        inStep = stringResource(R.string.library_sync_in_step),
        notSetUp = stringResource(R.string.library_sync_not_set_up),
        signedOut = stringResource(R.string.library_sync_signed_out),
        cloud = stringResource(R.string.library_sync_cloud),
        storage = stringResource(R.string.library_sync_storage),
        full = stringResource(R.string.library_storage_full),
        noAccount = stringResource(R.string.library_sync_no_account),
        signInFailed = stringResource(R.string.library_sync_sign_in_failed),
    )
}
