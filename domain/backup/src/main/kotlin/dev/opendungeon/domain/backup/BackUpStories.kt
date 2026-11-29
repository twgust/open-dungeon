package dev.opendungeon.domain.backup

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import kotlin.time.Clock

/**
 * Every story the player has, out to a file they keep and back in from one, so losing the phone never loses a
 * story. A backup holds each story whole: its setup, people and lore, every beat with its versions, its style, and
 * its ledger log. Drafts not yet begun, stories in the trash, the API key and the chosen models are not in it.
 */
public interface BackUpStories {
    /** Writes every story to [location]; gives how many went in. */
    public suspend fun backUp(location: String): Outcome<Int, BackupError>

    /**
     * Brings the stories in the backup at [location] onto the phone. A story the phone already has, in the trash or
     * not, is left as it is: a backup never overwrites play since.
     */
    public suspend fun restore(location: String): Outcome<Restored, BackupError>
}

/** What a restore did: how many stories it [brought] back, found [alreadyHere], or could not read. */
public data class Restored(val brought: Int, val alreadyHere: Int, val unreadable: Int)

/** Why a backup or a restore did not happen. */
public sealed interface BackupError {
    /** There is no story to back up, so no file was written: a file that held a backup still does. */
    public data object NothingToBackUp : BackupError

    /** The file could not be written or read; [cause] is kept for diagnosis, never shown. */
    public data class File(val cause: Throwable) : BackupError

    public data object NotABackup : BackupError

    /** The backup comes from a newer version of the app. */
    public data object TooNew : BackupError

    public data class Storage(val error: StorageError) : BackupError
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultBackUpStories(
    private val stories: StoryRepository,
    private val ledgers: LedgerRepository,
    private val codec: ArchiveCodec,
    private val files: BackupFiles,
    private val clock: Clock,
) : BackUpStories {

    override suspend fun backUp(location: String): Outcome<Int, BackupError> {
        val archived = stories.stories.first().mapNotNull { summary ->
            val story = when (val read = stories.story(summary.id)) {
                is Outcome.Success -> read.value ?: return@mapNotNull null
                is Outcome.Failure -> return Outcome.Failure(BackupError.Storage(read.error))
            }
            ArchivedStory(story, summary.playedAt, ledgers.log(story.id).first())
        }
        if (archived.isEmpty()) return Outcome.Failure(BackupError.NothingToBackUp)
        val text = codec.encode(Archive(clock.now(), archived))
        return files.write(location, text).fold(
            onSuccess = { Outcome.Success(archived.size) },
            onFailure = { Outcome.Failure(BackupError.File(it)) },
        )
    }

    override suspend fun restore(location: String): Outcome<Restored, BackupError> {
        val text = files.read(location).getOrElse { return Outcome.Failure(BackupError.File(it)) }
        val reading = when (val decoded = codec.decode(text)) {
            is ArchiveReading.Read -> decoded
            ArchiveReading.NotABackup -> return Outcome.Failure(BackupError.NotABackup)
            ArchiveReading.TooNew -> return Outcome.Failure(BackupError.TooNew)
        }
        var brought = 0
        var alreadyHere = 0
        for (archived in reading.archive.stories) {
            when (val written = stories.bring(archived.story, archived.playedAt)) {
                is Outcome.Failure -> return Outcome.Failure(BackupError.Storage(written.error))
                is Outcome.Success -> if (!written.value) {
                    alreadyHere++
                    continue
                }
            }
            // The story is in; should its log fail to go in, its beats are still there, and play reads them again.
            if (archived.log.isNotEmpty()) {
                val logged = ledgers.append(archived.story.id, archived.log)
                if (logged is Outcome.Failure) return Outcome.Failure(BackupError.Storage(logged.error))
            }
            brought++
        }
        return Outcome.Success(Restored(brought, alreadyHere, reading.unreadable))
    }
}
