package dev.opendungeon.feature.library.domain

import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.flatMap
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.backup.BackUpStories
import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.domain.cover.SyncCovers
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.domain.sync.SyncError
import dev.opendungeon.domain.sync.SyncStories
import dev.opendungeon.domain.sync.Synced
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId
import kotlin.time.Clock

/**
 * Every verb is called from the screen's thread and marks its work as running before it returns, so a second tap
 * that lands meanwhile sees it and is ignored.
 */
internal class DefaultStoryKeeper(
    private val scope: CoroutineScope,
    private val backups: BackUpStories,
    private val cloud: SyncStories,
    private val covers: SyncCovers,
    private val clock: Clock,
    private val zone: ZoneId,
) : StoryKeeper {

    private val mutableState = MutableStateFlow(KeeperState())
    override val state: StateFlow<KeeperState> = mutableState.asStateFlow()

    private val noticeChannel = Channel<KeeperNotice>(Channel.BUFFERED)
    override val notices: Flow<KeeperNotice> = noticeChannel.receiveAsFlow()

    /** The backup or restore under way, if any. */
    private var keeping: Job? = null

    init {
        cloud.account.onEach { account -> mutableState.update { it.copy(account = account) } }.launchIn(scope)
    }

    override fun shown() = syncing(quietly = true) { syncAll() }

    override fun syncNow() = syncing(quietly = false) { syncAll() }

    override fun signIn(credential: AccountCredential) = syncing(quietly = false) {
        cloud.signIn(credential).flatMap { syncAll() }
    }

    /** The stories, then their covers, which only follow stories already in step. */
    private suspend fun syncAll(): Outcome<Synced, SyncError> = cloud.sync().flatMap { synced ->
        covers.sync().map { synced }
    }

    override fun signOut() {
        scope.launch {
            val signedOut = cloud.signOut()
            if (signedOut is Outcome.Failure) tell(KeeperNotice.Sync.Failed(signedOut.error))
        }
    }

    override fun backupName(): String {
        val day = java.time.Instant.ofEpochMilli(clock.now().toEpochMilliseconds()).atZone(zone).toLocalDate()
        return "open-dungeon-$day.json"
    }

    override fun backUp(location: String) = keep {
        backups.backUp(location).toNotice(KeeperNotice.Backup::BackedUp)
    }

    override fun restore(location: String) = keep {
        backups.restore(location).toNotice(KeeperNotice.Backup::Restored)
    }

    /**
     * Runs [work], one sync at a time. A sync run [quietly] runs only while signed in, and tells only what it changed or
     * why it failed; one the player asked for always runs, and always tells how it went.
     */
    private fun syncing(quietly: Boolean, work: suspend () -> Outcome<Synced, SyncError>) {
        if (mutableState.value.syncing) return
        mutableState.update { it.copy(syncing = true) }
        scope.launch {
            val done = if (quietly && cloud.account.first() !is SyncAccount.SignedIn) null else work()
            mutableState.update { it.copy(syncing = false) }
            when (done) {
                null -> Unit
                is Outcome.Failure -> tell(KeeperNotice.Sync.Failed(done.error))
                is Outcome.Success -> if (!quietly || done.value != Synced()) tell(KeeperNotice.Sync.Done(done.value))
            }
        }
    }

    /** Runs [work], one backup or restore at a time: a second tap while one runs is ignored, never run twice. */
    private fun keep(work: suspend () -> KeeperNotice.Backup) {
        if (keeping?.isActive == true) return
        keeping = scope.launch { tell(work()) }
    }

    private fun tell(notice: KeeperNotice) {
        noticeChannel.trySend(notice)
    }

    private inline fun <T> Outcome<T, BackupError>.toNotice(done: (T) -> KeeperNotice.Backup): KeeperNotice.Backup =
        when (this) {
            is Outcome.Success -> done(value)
            is Outcome.Failure -> KeeperNotice.Backup.Failed(error)
        }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultStoryKeeperFactory(
    private val backups: BackUpStories,
    private val cloud: SyncStories,
    private val covers: SyncCovers,
    private val clock: Clock,
) : StoryKeeper.Factory {
    override fun create(scope: CoroutineScope): StoryKeeper =
        DefaultStoryKeeper(scope, backups, cloud, covers, clock, ZoneId.systemDefault())
}
