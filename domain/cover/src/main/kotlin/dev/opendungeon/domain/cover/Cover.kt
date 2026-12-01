package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

/**
 * A story's cover as the phone keeps it: an encoded image in the local [file], told apart from any other painting by
 * [hash], and painted at [paintedAt], which decides between two phones that each painted one.
 */
public data class Cover(val story: StoryId, val hash: String, val paintedAt: Instant, val file: String)

/**
 * Where the phone keeps the stories' covers, one each at most.
 *
 * Storage failures are expected, if rare, and come back as [StorageError]; nothing here throws them.
 */
public interface CoverRepository {
    /** Every cover kept, by story, after every change. A store that cannot be read offers none. */
    public val covers: Flow<Map<StoryId, Cover>>

    /** [story]'s cover after every change, or `null` while it has none. */
    public fun cover(story: StoryId): Flow<Cover?> = covers.map { it[story] }.distinctUntilChanged()

    /** Keeps [image], an encoded image, as [story]'s cover painted at [paintedAt], in place of any it had. */
    public suspend fun keep(story: StoryId, image: ByteArray, paintedAt: Instant): Outcome<Cover, StorageError>

    /** The encoded image [cover] keeps. */
    public suspend fun read(cover: Cover): Outcome<ByteArray, StorageError>

    /** Lets go of every cover but those of [stories]: the others' stories are gone. */
    public suspend fun keepOnly(stories: Set<StoryId>): Outcome<Unit, StorageError>
}
