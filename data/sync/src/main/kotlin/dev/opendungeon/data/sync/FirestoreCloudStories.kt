package dev.opendungeon.data.sync

import com.google.firebase.FirebaseException
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.sync.CloudCopy
import dev.opendungeon.domain.sync.CloudEntry
import dev.opendungeon.domain.sync.CloudStories
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.tasks.await
import kotlin.time.Clock

/**
 * The stories in Firestore, under the signed-in player alone: `users/{uid}/stories/{story}` says a story's hash and
 * how many parts its record has, and `…/parts/{n}` hold the record's text in order, since a long story outgrows one
 * document. A story and its parts are written in one batch, so a reader never meets half of one. What a conflict
 * replaced goes to `users/{uid}/aside/{story}-{millis}`, laid out alike. The security rules let a player reach only
 * their own `users/{uid}`; see firestore.rules.
 *
 * Every read asks the server, never the offline cache, so a sync never acts on what the cloud used to hold.
 */
@Inject
@ContributesBinding(AppScope::class)
public class FirestoreCloudStories(private val cloud: FirebaseCloud, private val clock: Clock) : CloudStories {

    private val firestore: FirebaseFirestore? get() = cloud.app?.let(FirebaseFirestore::getInstance)

    override suspend fun entries(user: CloudUser): Outcome<List<CloudEntry>, SyncError> = firestore { db ->
        db.stories(user).get(Source.SERVER).await().documents.map { header ->
            CloudEntry(StoryId(header.id), header.getString(HASH).takeUnless { header.getBoolean(BURIED) == true })
        }
    }

    override suspend fun read(user: CloudUser, story: StoryId): Outcome<CloudCopy?, SyncError> = firestore { db ->
        val header = db.stories(user).document(story.value).get(Source.SERVER).await()
        val hash = header.getString(HASH)
        if (!header.exists() || header.getBoolean(BURIED) == true || hash == null) return@firestore null
        val parts = header.reference.collection(PARTS).get(Source.SERVER).await().documents
            .sortedBy { it.id.toInt() }
            .map { it.getString(TEXT).orEmpty() }
        CloudCopy(hash, parts.joinToString(""))
    }

    override suspend fun write(user: CloudUser, story: StoryId, copy: CloudCopy): Outcome<Unit, SyncError> =
        firestore { db -> db.put(db.stories(user).document(story.value), copy) }

    override suspend fun bury(user: CloudUser, story: StoryId): Outcome<Unit, SyncError> = firestore { db ->
        val header = db.stories(user).document(story.value)
        val had = header.get(Source.SERVER).await().getLong(PART_COUNT)?.toInt() ?: 0
        val batch = db.batch()
        repeat(had) { batch.delete(header.collection(PARTS).document(it.toString())) }
        batch.set(header, mapOf(HASH to null, PART_COUNT to 0, BURIED to true, AT to FieldValue.serverTimestamp()))
        batch.commit().await()
    }

    override suspend fun setAside(user: CloudUser, story: StoryId, copy: CloudCopy): Outcome<Unit, SyncError> =
        firestore { db ->
            val aside = db.collection(USERS).document(user.id).collection(ASIDE)
                .document("${story.value}-${clock.now().toEpochMilliseconds()}")
            db.put(aside, copy)
        }

    /** Writes [copy] at [header], its text in parts, dropping any parts a longer copy left. */
    private suspend fun FirebaseFirestore.put(header: DocumentReference, copy: CloudCopy) {
        val had = header.get(Source.SERVER).await().getLong(PART_COUNT)?.toInt() ?: 0
        val parts = copy.text.chunked(PART_LENGTH).ifEmpty { listOf("") }
        val batch = batch()
        parts.forEachIndexed {
            i,
            text,
            ->
            batch.set(header.collection(PARTS).document(i.toString()), mapOf(TEXT to text))
        }
        for (stale in parts.size until had) batch.delete(header.collection(PARTS).document(stale.toString()))
        batch.set(
            header,
            mapOf(HASH to copy.hash, PART_COUNT to parts.size, BURIED to false, AT to FieldValue.serverTimestamp()),
        )
        batch.commit().await()
    }

    private fun FirebaseFirestore.stories(user: CloudUser): CollectionReference =
        collection(USERS).document(user.id).collection(STORIES)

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
        const val STORIES = "stories"
        const val ASIDE = "aside"
        const val PARTS = "parts"
        const val HASH = "hash"
        const val PART_COUNT = "partCount"
        const val BURIED = "buried"
        const val AT = "at"
        const val TEXT = "text"

        /**
         * Characters per part. A document holds at most 1 MiB, and a character takes at most four bytes in UTF-8, so
         * this leaves room for the field's name and the document's own overhead.
         */
        const val PART_LENGTH = 200_000
    }
}
