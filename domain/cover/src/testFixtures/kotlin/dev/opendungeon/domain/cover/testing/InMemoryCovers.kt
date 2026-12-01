package dev.opendungeon.domain.cover.testing

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.cover.Cover
import dev.opendungeon.domain.cover.CoverRepository
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlin.time.Instant

/** Covers in a map, each image's hash its own text, so a test can tell paintings apart by what they say. */
public class InMemoryCovers(vararg covers: Pair<Cover, ByteArray>) : CoverRepository {

    private val images = covers.associate { (cover, image) -> cover.story to image }.toMutableMap()
    private val stored = MutableStateFlow(covers.associate { (cover, _) -> cover.story to cover })

    /** Makes the next writes fail with [StorageError.Full]. */
    public var broken: Boolean = false

    override val covers: Flow<Map<StoryId, Cover>> = stored

    public fun image(story: StoryId): ByteArray? = images[story]

    override suspend fun keep(story: StoryId, image: ByteArray, paintedAt: Instant): Outcome<Cover, StorageError> {
        if (broken) return Outcome.Failure(StorageError.Full)
        val cover = Cover(story, image.decodeToString(), paintedAt, "covers/${story.value}")
        images[story] = image
        stored.update { it + (story to cover) }
        return Outcome.Success(cover)
    }

    override suspend fun read(cover: Cover): Outcome<ByteArray, StorageError> =
        images[cover.story]?.let { Outcome.Success(it) }
            ?: Outcome.Failure(StorageError.Failed(NoSuchElementException()))

    override suspend fun keepOnly(stories: Set<StoryId>): Outcome<Unit, StorageError> {
        if (broken) return Outcome.Failure(StorageError.Full)
        images.keys.retainAll(stories)
        stored.update { it.filterKeys(stories::contains) }
        return Outcome.Success(Unit)
    }

    public companion object {
        /** A cover whose image is [text], painted at [at] seconds. */
        public fun cover(story: String, text: String, at: Long): Pair<Cover, ByteArray> =
            Cover(StoryId(story), text, Instant.fromEpochSeconds(at), "covers/$story") to text.encodeToByteArray()
    }
}
