package dev.opendungeon.domain.sync

import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.flatMap
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.backup.ArchiveCodec
import dev.opendungeon.domain.backup.ArchivedStory
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/** Whether the stories can sync, and as whom. */
public sealed interface SyncAccount {
    /** This build has no cloud project to sync with. */
    public data object NotSetUp : SyncAccount

    public data object SignedOut : SyncAccount

    public data class SignedIn(val user: CloudUser) : SyncAccount
}

/** What a sync did: stories [sent] up, [brought] down, [removed] on one side as the other had, and [unreadable]. */
public data class Synced(
    val sent: Int = 0,
    val brought: Int = 0,
    val removed: Int = 0,
    /** Stories played on two phones apart: the one played last is kept, the other set aside in the cloud. */
    val conflicts: Int = 0,
    /** Cloud records from a newer app, or that no longer hold together, left as they are. */
    val unreadable: Int = 0,
)

/**
 * Keeps the phone's stories in step with the player's cloud account. The phone stays the source of truth: play never
 * waits on the cloud, and a sync runs when the library asks for one.
 *
 * A story changed on one side since the last sync goes to the other, whole, with its ledger log; one taken off one
 * side goes to the other's trash. A story changed on both sides keeps the version played last, and the other is set
 * aside in the cloud, never lost. Stories in the trash are as good as taken off; bringing one back sends it again.
 */
public interface SyncStories {
    public val account: Flow<SyncAccount>

    /**
     * Signs in as the account [credential] proves, after forgetting what was in step with any account before: marks
     * made against one account never decide what another one's stories do.
     */
    public suspend fun signIn(credential: AccountCredential): Outcome<CloudUser, SyncError>

    /**
     * Signs out and forgets what was in step, which belongs to the account. The stories on the phone stay. Fails, still
     * signed out, only when the marks could not be forgotten; the next sign-in forgets them first again.
     */
    public suspend fun signOut(): Outcome<Unit, SyncError>

    public suspend fun sync(): Outcome<Synced, SyncError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultSyncStories(
    private val cloudAccount: CloudAccount,
    private val cloud: CloudStories,
    private val marks: SyncMarks,
    private val stories: StoryRepository,
    private val ledgers: LedgerRepository,
    private val codec: ArchiveCodec,
) : SyncStories {

    private val syncing = Mutex()

    override val account: Flow<SyncAccount> = cloudAccount.user.map { user ->
        when {
            !cloudAccount.configured -> SyncAccount.NotSetUp
            user == null -> SyncAccount.SignedOut
            else -> SyncAccount.SignedIn(user)
        }
    }

    override suspend fun signIn(credential: AccountCredential): Outcome<CloudUser, SyncError> {
        if (!cloudAccount.configured) return Outcome.Failure(SyncError.NotSetUp)
        return syncing.withLock { stored { marks.clear() } }.flatMap { cloudAccount.signIn(credential) }
    }

    override suspend fun signOut(): Outcome<Unit, SyncError> = syncing.withLock {
        cloudAccount.signOut()
        stored { marks.clear() }
    }

    override suspend fun sync(): Outcome<Synced, SyncError> = syncing.withLock {
        if (!cloudAccount.configured) return Outcome.Failure(SyncError.NotSetUp)
        val user = cloudAccount.user.first() ?: return Outcome.Failure(SyncError.SignedOut)
        val remote = when (val read = cloud.entries(user)) {
            is Outcome.Failure -> return read
            is Outcome.Success -> read.value.associate { it.story to it.hash }
        }
        val local = when (val read = local()) {
            is Outcome.Failure -> return Outcome.Failure(SyncError.Storage(read.error))
            is Outcome.Success -> read.value
        }
        val marked = when (val read = marks.all()) {
            is Outcome.Failure -> return Outcome.Failure(SyncError.Storage(read.error))
            is Outcome.Success -> read.value
        }
        var synced = Synced()
        for (id in local.keys + remote.keys + marked.keys) {
            val step = StorySync(user, id, local[id], remote[id], marked[id])
            synced = when (val done = step.run()) {
                is Outcome.Failure -> return done
                is Outcome.Success -> synced + done.value
            }
        }
        Outcome.Success(synced)
    }

    /** Every story on the phone, out of the trash, as its record. */
    private suspend fun local(): Outcome<Map<StoryId, Local>, StorageError> {
        val found = LinkedHashMap<StoryId, Local>()
        for (summary in stories.stories.first()) {
            val story = when (val read = stories.story(summary.id)) {
                is Outcome.Failure -> return read
                is Outcome.Success -> read.value ?: continue
            }
            val archived = ArchivedStory(story, summary.playedAt, ledgers.log(story.id).first())
            val text = codec.encodeStory(archived)
            found[story.id] = Local(archived, CloudCopy(hashOf(text), text))
        }
        return Outcome.Success(found)
    }

    /** One story's step: which side changed since [marked], and what goes where. */
    private inner class StorySync(
        private val user: CloudUser,
        private val id: StoryId,
        private val local: Local?,
        /** The cloud's hash; `null` when it has none or buried it. */
        private val remote: String?,
        private val marked: String?,
    ) {
        private val localChanged = local?.copy?.hash != marked
        private val remoteChanged = remote != marked

        suspend fun run(): Outcome<Synced, SyncError> = when {
            local?.copy?.hash == remote -> settle(remote).map { Synced() }
            !localChanged -> if (remote == null) takeOff() else bring()
            !remoteChanged -> if (local == null) bury() else send()
            local == null -> bring()
            remote == null -> send()
            else -> resolve(local)
        }

        /** Played on both phones apart: the one played last is kept; the other's play is set aside. */
        private suspend fun resolve(local: Local): Outcome<Synced, SyncError> {
            val theirs = when (val read = cloud.read(user, id)) {
                is Outcome.Failure -> return read
                is Outcome.Success -> read.value ?: return send()
            }
            val their = codec.decodeStory(theirs.text) ?: return Outcome.Success(Synced(unreadable = 1))
            val ours = local.archived.playedAt >= their.playedAt
            val aside = cloud.setAside(user, id, if (ours) theirs else local.copy)
            if (aside is Outcome.Failure) return aside
            val kept = if (ours) send() else write(their, theirs.hash).map { Synced(brought = 1) }
            return kept.map { it.copy(conflicts = 1) }
        }

        private suspend fun send(): Outcome<Synced, SyncError> {
            val copy = local!!.copy
            return cloud.write(user, id, copy).flatMap { settle(copy.hash) }.map { Synced(sent = 1) }
        }

        private suspend fun bring(): Outcome<Synced, SyncError> {
            val theirs = when (val read = cloud.read(user, id)) {
                is Outcome.Failure -> return read
                is Outcome.Success -> read.value ?: return settle(null).map { Synced() }
            }
            val their = codec.decodeStory(theirs.text) ?: return Outcome.Success(Synced(unreadable = 1))
            return write(their, theirs.hash).map { Synced(brought = 1) }
        }

        /** Taken off the other phone: here it goes to the trash, where it can still be brought back. */
        private suspend fun takeOff(): Outcome<Synced, SyncError> =
            stored { stories.trash(id) }.flatMap { settle(null) }.map { Synced(removed = 1) }

        private suspend fun bury(): Outcome<Synced, SyncError> =
            cloud.bury(user, id).flatMap { settle(null) }.map { Synced(removed = 1) }

        /** Writes [their] story over the phone's, its log with it. */
        private suspend fun write(their: ArchivedStory, hash: String): Outcome<Unit, SyncError> =
            stored { stories.overwrite(their.story, their.playedAt) }
                .flatMap { stored { ledgers.replace(id, their.log) } }
                .flatMap { settle(hash) }

        private suspend fun settle(hash: String?): Outcome<Unit, SyncError> =
            stored { if (hash == null) marks.forget(id) else marks.mark(id, hash) }
    }

    private class Local(val archived: ArchivedStory, val copy: CloudCopy)

    private companion object {
        fun hashOf(text: String): String = MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

        /** Runs [write] on the phone's storage; its failure is the sync's. */
        inline fun stored(write: () -> Outcome<Unit, StorageError>): Outcome<Unit, SyncError> =
            when (val written = write()) {
                is Outcome.Failure -> Outcome.Failure(SyncError.Storage(written.error))
                is Outcome.Success -> written
            }

        operator fun Synced.plus(other: Synced) = Synced(
            sent + other.sent,
            brought + other.brought,
            removed + other.removed,
            conflicts + other.conflicts,
            unreadable + other.unreadable,
        )
    }
}
