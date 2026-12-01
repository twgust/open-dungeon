package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.opendungeon.domain.sync.CloudAccount
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import kotlin.time.Instant

/** A cover as the cloud keeps it, without its image: which painting it is, and when it was painted. */
public data class CloudCoverEntry(val story: StoryId, val hash: String, val paintedAt: Instant)

/** The covers kept in the signed-in player's cloud account, one each at most, apart from the stories. */
public interface CloudCovers {
    public suspend fun entries(user: CloudUser): Outcome<List<CloudCoverEntry>, SyncError>

    /** [story]'s cover's encoded image, or `null` when the cloud keeps none. */
    public suspend fun read(user: CloudUser, story: StoryId): Outcome<ByteArray?, SyncError>

    public suspend fun write(user: CloudUser, entry: CloudCoverEntry, image: ByteArray): Outcome<Unit, SyncError>
}

/**
 * Keeps the covers in step with the cloud, after the stories: the cover of each story on the phone goes where the
 * other side lacks it, and where two phones each painted one, the one painted last is kept on both. Covers of
 * stories the phone does not have stay where they are.
 */
public fun interface SyncCovers {
    public suspend fun sync(): Outcome<Unit, SyncError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultSyncCovers(
    private val account: CloudAccount,
    private val cloud: CloudCovers,
    private val covers: CoverRepository,
    private val stories: StoryRepository,
) : SyncCovers {

    override suspend fun sync(): Outcome<Unit, SyncError> {
        if (!account.configured) return Outcome.Failure(SyncError.NotSetUp)
        val user = account.user.first() ?: return Outcome.Failure(SyncError.SignedOut)
        val inCloud = when (val entries = cloud.entries(user)) {
            is Outcome.Failure -> return entries
            is Outcome.Success -> entries.value.associateBy(CloudCoverEntry::story)
        }
        val kept = stories.stories.first().mapTo(HashSet()) { it.id }
        val onPhone = covers.covers.first().filterKeys(kept::contains)
        for (local in onPhone.values) {
            val remote = inCloud[local.story]
            if (local.goesUp(remote)) {
                val sent = send(user, local)
                if (sent is Outcome.Failure) return sent
            }
        }
        for (remote in inCloud.values.filter { it.story in kept }) {
            if (remote.comesDown(onPhone[remote.story])) {
                val brought = bring(user, remote)
                if (brought is Outcome.Failure) return brought
            }
        }
        return Outcome.Success(Unit)
    }

    /** The phone's cover goes up when the cloud has none for its story, or an older, other one. */
    private fun Cover.goesUp(remote: CloudCoverEntry?): Boolean =
        remote == null || (remote.hash != hash && paintedAt > remote.paintedAt)

    /** The cloud's cover comes down when the phone has none for its story, or an older, other one. */
    private fun CloudCoverEntry.comesDown(local: Cover?): Boolean =
        local == null || (local.hash != hash && local.paintedAt < paintedAt)

    private suspend fun send(user: CloudUser, cover: Cover): Outcome<Unit, SyncError> =
        when (val image = covers.read(cover)) {
            is Outcome.Failure -> Outcome.Failure(SyncError.Storage(image.error))
            is Outcome.Success -> cloud.write(
                user,
                CloudCoverEntry(cover.story, cover.hash, cover.paintedAt),
                image.value,
            )
        }

    /** Brings [entry]'s cover down, in place of the phone's. */
    private suspend fun bring(user: CloudUser, entry: CloudCoverEntry): Outcome<Unit, SyncError> {
        val image = when (val read = cloud.read(user, entry.story)) {
            is Outcome.Failure -> return read
            is Outcome.Success -> read.value ?: return Outcome.Success(Unit)
        }
        return when (val kept = covers.keep(entry.story, image, entry.paintedAt)) {
            is Outcome.Failure -> Outcome.Failure(SyncError.Storage(kept.error))
            is Outcome.Success -> Outcome.Success(Unit)
        }
    }
}
