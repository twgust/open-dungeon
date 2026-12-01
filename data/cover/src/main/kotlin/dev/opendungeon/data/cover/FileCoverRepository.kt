package dev.opendungeon.data.cover

import android.content.Context
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.cover.Cover
import dev.opendungeon.domain.cover.CoverRepository
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.time.Instant

/**
 * Covers as files in the app's own storage, one per story, named `{story}_{paintedAt millis}_{hash}.cover`, so the
 * file alone says which painting it is and when it was painted. A cover is written beside the old one and renamed into
 * place, so a reader never meets half an image.
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class FileCoverRepository(context: Context) : CoverRepository {

    private val folder = File(context.filesDir, FOLDER)
    private val writing = Mutex()

    /** Every cover as last read from the folder; `null` until first read. */
    private val listed = MutableStateFlow<Map<StoryId, Cover>?>(null)

    override val covers: Flow<Map<StoryId, Cover>> = listed
        .onStart { if (listed.value == null) writing.withLock { if (listed.value == null) listed.value = list() } }
        .filterNotNull()

    override suspend fun keep(story: StoryId, image: ByteArray, paintedAt: Instant): Outcome<Cover, StorageError> =
        stored {
            folder.mkdirs()
            val cover = Cover(story, sha256(image), paintedAt, "")
            val file = File(folder, nameOf(cover))
            val partial = File(folder, "${file.name}$PARTIAL")
            partial.writeBytes(image)
            if (!partial.renameTo(file)) throw IOException("Could not move ${partial.name} into place")
            filesOf(story).filter { it != file }.forEach(File::delete)
            cover.copy(file = file.path)
        }

    override suspend fun read(cover: Cover): Outcome<ByteArray, StorageError> = try {
        Outcome.Success(withContext(Dispatchers.IO) { File(cover.file).readBytes() })
    } catch (e: IOException) {
        Outcome.Failure(e.asStorageError())
    }

    override suspend fun keepOnly(stories: Set<StoryId>): Outcome<Unit, StorageError> = stored {
        val keep = stories.mapTo(HashSet()) { it.value }
        folder.listFiles().orEmpty().filter { coverOf(it)?.story?.value !in keep }.forEach(File::delete)
    }

    /** Runs [change] alone, on the IO threads, then lists the folder again. */
    private suspend fun <T> stored(change: () -> T): Outcome<T, StorageError> = writing.withLock {
        withContext(Dispatchers.IO) {
            try {
                Outcome.Success(change())
            } catch (e: IOException) {
                Outcome.Failure(e.asStorageError())
            } finally {
                listed.value = list()
            }
        }
    }

    private fun list(): Map<StoryId, Cover> = folder.listFiles().orEmpty()
        .mapNotNull(::coverOf)
        .groupBy(Cover::story)
        .mapValues { (_, covers) -> covers.maxBy(Cover::paintedAt) }

    private fun filesOf(story: StoryId): List<File> =
        folder.listFiles().orEmpty().filter { coverOf(it)?.story == story }

    private fun coverOf(file: File): Cover? {
        if (!file.name.endsWith(EXTENSION)) return null
        val parts = file.name.removeSuffix(EXTENSION).split(SEPARATOR)
        if (parts.size < PARTS) return null
        val millis = parts[parts.size - 2].toLongOrNull() ?: return null
        val story = parts.dropLast(2).joinToString(SEPARATOR)
        return Cover(StoryId(story), parts.last(), Instant.fromEpochMilliseconds(millis), file.path)
    }

    private fun nameOf(cover: Cover): String =
        listOf(cover.story.value, cover.paintedAt.toEpochMilliseconds(), cover.hash).joinToString(SEPARATOR) + EXTENSION

    private fun IOException.asStorageError(): StorageError =
        if (folder.usableSpace == 0L) StorageError.Full else StorageError.Failed(this)

    private companion object {
        const val FOLDER = "covers"
        const val EXTENSION = ".cover"
        const val PARTIAL = ".partial"
        const val SEPARATOR = "_"
        const val PARTS = 3

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
