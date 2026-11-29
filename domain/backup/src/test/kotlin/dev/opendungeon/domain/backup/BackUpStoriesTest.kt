package dev.opendungeon.domain.backup

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Instant

class BackUpStoriesTest {

    private fun story(id: String) = Story(
        id = StoryId(id),
        setup = StorySetup(),
        beats = listOf(Beat(BeatId("$id-1"), Beat.Kind.Opening, "Once, $id.")),
    )

    private val salt = story("salt")
    private val linden = story("linden")
    private val dawn = BeatId("salt-1").let { beat ->
        LedgerOp.Scene(OpId("s"), Source.Scraper(beat), beat, StoryTime("dawn"), emptySet())
    }

    /** Keeps the archive itself, so a test sees what went in and what comes back without a format. */
    private class KeptArchives : ArchiveCodec {
        val kept = mutableListOf<Archive>()
        var reading: ArchiveReading? = null

        override fun encode(archive: Archive): String {
            kept += archive
            return "archive ${kept.lastIndex}"
        }

        override fun decode(text: String): ArchiveReading =
            reading ?: ArchiveReading.Read(kept[text.removePrefix("archive ").toInt()], unreadable = 0)

        override fun encodeStory(story: ArchivedStory): String = error("A backup encodes whole archives")

        override fun decodeStory(text: String): ArchivedStory? = error("A backup decodes whole archives")
    }

    private class Files : BackupFiles {
        val files = mutableMapOf<String, String>()
        var broken = false

        override suspend fun write(location: String, text: String): Outcome<Unit, BackupError.File> {
            if (broken) return Outcome.Failure(BackupError.File(IOException("revoked")))
            files[location] = text
            return Outcome.Success(Unit)
        }

        override suspend fun read(location: String): Outcome<String, BackupError.File> =
            files[location]?.let { Outcome.Success(it) } ?: Outcome.Failure(BackupError.File(IOException("missing")))
    }

    private val made = Instant.fromEpochMilliseconds(5_000)
    private val clock = object : Clock {
        override fun now(): Instant = made
    }
    private val codec = KeptArchives()
    private val files = Files()

    private fun backups(stories: InMemoryStories, ledgers: InMemoryLedgers) =
        DefaultBackUpStories(stories, ledgers, codec, files, clock)

    @Test
    fun `a backup holds every story whole, when it was played, and its log`() = runTest {
        val stories = InMemoryStories(salt, linden)
        val ledgers = InMemoryLedgers(mapOf(salt.id to listOf(dawn)))

        assertEquals(Outcome.Success(2), backups(stories, ledgers).backUp("doc://backup"))

        val archive = codec.kept.single()
        assertEquals(made, archive.madeAt)
        assertEquals(setOf(salt, linden), archive.stories.map { it.story }.toSet())
        assertEquals(listOf(dawn), archive.stories.single { it.story == salt }.log)
        assertEquals(Instant.fromEpochMilliseconds(0), archive.stories.first().playedAt)
        assertEquals("archive 0", files.files["doc://backup"])
    }

    @Test
    fun `with no story there is nothing to back up, and the file is left as it was`() = runTest {
        files.files["doc://backup"] = "an older backup"

        val outcome = backups(InMemoryStories(), InMemoryLedgers()).backUp("doc://backup")

        assertEquals(Outcome.Failure(BackupError.NothingToBackUp), outcome)
        assertEquals("an older backup", files.files["doc://backup"])
    }

    @Test
    fun `a file that cannot be written fails the backup`() = runTest {
        files.broken = true
        val outcome = backups(InMemoryStories(salt), InMemoryLedgers()).backUp("doc://backup")
        assertIs<BackupError.File>(assertIs<Outcome.Failure<BackupError>>(outcome).error)
    }

    @Test
    fun `a restore brings back what the phone lacks, with its log, and leaves what it has`() = runTest {
        backups(InMemoryStories(salt, linden), InMemoryLedgers(mapOf(salt.id to listOf(dawn)))).backUp("doc://b")
        val kept = linden.copy(guide = "played since")
        val stories = InMemoryStories(kept)
        val ledgers = InMemoryLedgers()

        val outcome = backups(stories, ledgers).restore("doc://b")

        assertEquals(Outcome.Success(Restored(brought = 1, alreadyHere = 1, unreadable = 0)), outcome)
        assertEquals(salt, stories.stored(salt.id))
        assertEquals(kept, stories.stored(linden.id), "a backup never overwrites play since")
        assertEquals(listOf(dawn), ledgers.log(salt.id).first())
        assertEquals(emptyList(), ledgers.log(linden.id).first())
    }

    @Test
    fun `what is not a backup, or is from a newer app, or cannot be read, restores nothing`() = runTest {
        val stories = InMemoryStories()
        val restore = backups(stories, InMemoryLedgers())

        assertIs<BackupError.File>(assertIs<Outcome.Failure<BackupError>>(restore.restore("doc://none")).error)

        files.files["doc://other"] = "{}"
        codec.reading = ArchiveReading.NotABackup
        assertEquals(Outcome.Failure(BackupError.NotABackup), restore.restore("doc://other"))
        codec.reading = ArchiveReading.TooNew
        assertEquals(Outcome.Failure(BackupError.TooNew), restore.restore("doc://other"))
        assertEquals(emptyList(), stories.stories.first())
    }

    @Test
    fun `a story the phone cannot store fails the restore`() = runTest {
        backups(InMemoryStories(salt), InMemoryLedgers()).backUp("doc://b")
        val stories = InMemoryStories().apply { fail = 1 }

        assertEquals(
            Outcome.Failure(BackupError.Storage(StorageError.Full)),
            backups(stories, InMemoryLedgers()).restore("doc://b"),
        )
    }
}
