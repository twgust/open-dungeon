package dev.opendungeon.data.cover

import com.google.firebase.FirebaseException
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.data.sync.FirebaseCloud
import dev.opendungeon.domain.cover.CloudCoverEntry
import dev.opendungeon.domain.cover.CloudCovers
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.tasks.await
import kotlin.time.Instant

/**
 * The covers in Firestore beside the stories, under the signed-in player alone: `users/{uid}/covers/{story}` says
 * which painting a cover is and when it was painted, and `…/image/0` holds the image, so listing covers never
 * downloads them. Both are written in one batch. The security rules already let a player reach only their own
 * `users/{uid}`.
 */
@Inject
@ContributesBinding(AppScope::class)
public class FirestoreCloudCovers(private val cloud: FirebaseCloud) : CloudCovers {

    private val firestore: FirebaseFirestore? get() = cloud.app?.let(FirebaseFirestore::getInstance)

    override suspend fun entries(user: CloudUser): Outcome<List<CloudCoverEntry>, SyncError> = firestore { db ->
        db.covers(user).get(Source.SERVER).await().documents.mapNotNull { header ->
            val hash = header.getString(HASH) ?: return@mapNotNull null
            val at = header.getTimestamp(PAINTED_AT) ?: return@mapNotNull null
            CloudCoverEntry(StoryId(header.id), hash, Instant.fromEpochSeconds(at.seconds, at.nanoseconds))
        }
    }

    override suspend fun read(user: CloudUser, story: StoryId): Outcome<ByteArray?, SyncError> = firestore { db ->
        db.covers(user).document(story.value).collection(IMAGE).document(ONLY)
            .get(Source.SERVER).await()
            .getBlob(DATA)?.toBytes()
    }

    override suspend fun write(user: CloudUser, entry: CloudCoverEntry, image: ByteArray): Outcome<Unit, SyncError> =
        firestore { db ->
            val header = db.covers(user).document(entry.story.value)
            val paintedAt = Timestamp(entry.paintedAt.epochSeconds, entry.paintedAt.nanosecondsOfSecond)
            db.batch()
                .set(header.collection(IMAGE).document(ONLY), mapOf(DATA to Blob.fromBytes(image)))
                .set(header, mapOf(HASH to entry.hash, PAINTED_AT to paintedAt))
                .commit()
                .await()
        }

    private fun FirebaseFirestore.covers(user: CloudUser): CollectionReference =
        collection(USERS).document(user.id).collection(COVERS)

    /** Runs [block] against Firestore; a build without a cloud, or a cloud that fails, says so. */
    private suspend fun <T> firestore(block: suspend (FirebaseFirestore) -> T): Outcome<T, SyncError> {
        val db = firestore ?: return Outcome.Failure(SyncError.NotSetUp)
        return try {
            Outcome.Success(block(db))
        } catch (e: FirebaseException) {
            Outcome.Failure(SyncError.Cloud(e))
        }
    }

    private companion object {
        const val USERS = "users"
        const val COVERS = "covers"
        const val IMAGE = "image"
        const val ONLY = "0"
        const val HASH = "hash"
        const val PAINTED_AT = "paintedAt"
        const val DATA = "data"
    }
}
