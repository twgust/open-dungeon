package dev.opendungeon.domain.sync

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.Flow

/** The player, signed in to their cloud account; [email] for showing who, when the account says. */
public data class CloudUser(val id: String, val email: String?)

/** Signing in to the cloud account the stories are kept in, with the player's own Google account. */
public interface CloudAccount {
    /** Whether this build of the app has a cloud project to sync with at all. */
    public val configured: Boolean

    /** Who is signed in, after every change; `null` while nobody is. */
    public val user: Flow<CloudUser?>

    /** Signs in with a Google ID token the system's account picker gave. */
    public suspend fun signIn(googleIdToken: String): Outcome<CloudUser, SyncError>

    public suspend fun signOut()
}

/**
 * The stories as kept in the signed-in player's cloud account, one record each in the text [ArchiveCodec.encodeStory]
 * writes, under the hash of that text. A story taken off is buried: its record says it is gone, so another phone
 * that still has it learns so rather than bring it back.
 */
public interface CloudStories {
    /** Every story the account keeps or buried. */
    public suspend fun entries(user: CloudUser): Outcome<List<CloudEntry>, SyncError>

    /** [story]'s record, or `null` when there is none or it is buried. */
    public suspend fun read(user: CloudUser, story: StoryId): Outcome<CloudCopy?, SyncError>

    public suspend fun write(user: CloudUser, story: StoryId, copy: CloudCopy): Outcome<Unit, SyncError>

    public suspend fun bury(user: CloudUser, story: StoryId): Outcome<Unit, SyncError>

    /**
     * Keeps [copy] of [story] apart from the stories, where nothing reads it back: what a story held before a newer
     * version from another phone replaced it, so two phones playing the same story apart never lose either's play.
     */
    public suspend fun setAside(user: CloudUser, story: StoryId, copy: CloudCopy): Outcome<Unit, SyncError>
}

/** A story as the cloud keeps it: its record's [hash], or `null` when it was buried. */
public data class CloudEntry(val story: StoryId, val hash: String?)

/** A story's record and the hash of its text. */
public data class CloudCopy(val hash: String, val text: String)

/**
 * The hash each story had when it was last in step with the cloud, so a sync can tell which side changed since.
 * A story that never was has none.
 */
public interface SyncMarks {
    public suspend fun all(): Map<StoryId, String>

    public suspend fun mark(story: StoryId, hash: String)

    public suspend fun forget(story: StoryId)

    /** Forgets every mark: they belong to the account signed in when they were made. */
    public suspend fun clear()
}

/** Why a sync, or signing in, did not happen. */
public sealed interface SyncError {
    /** This build has no cloud project to sync with. */
    public data object NotSetUp : SyncError

    public data object SignedOut : SyncError

    /** The cloud could not be reached or refused; [cause] is kept for diagnosis, never shown. */
    public data class Cloud(val cause: Throwable) : SyncError

    public data class Storage(val error: StorageError) : SyncError
}
