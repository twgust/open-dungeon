package dev.opendungeon.domain.backup

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.story.Story
import kotlin.time.Instant

/** Every story the phone had when it was backed up, each whole, with its ledger log. */
public data class Archive(val madeAt: Instant, val stories: List<ArchivedStory>)

/** One story as backed up: the story, when it was last played, and its ledger log, oldest first. */
public data class ArchivedStory(val story: Story, val playedAt: Instant, val log: List<LedgerOp>)

/** Turns an [Archive] into the text of a backup file and back. The format is the implementation's to keep stable. */
public interface ArchiveCodec {
    public fun encode(archive: Archive): String

    public fun decode(text: String): ArchiveReading

    /**
     * One story on its own, as a backup holds each, for a copy of it kept elsewhere. The same story always encodes to
     * the same text, so the text tells whether it changed.
     */
    public fun encodeStory(story: ArchivedStory): String

    /** The story [encodeStory] made, or `null` when [text] does not hold one together or comes from a newer app. */
    public fun decodeStory(text: String): ArchivedStory?
}

/** What reading a backup file found. */
public sealed interface ArchiveReading {
    /** The archive, and how many of its stories could not be read and were left out. */
    public data class Read(val archive: Archive, val unreadable: Int) : ArchiveReading

    /** The text is not a backup this app made. */
    public data object NotABackup : ArchiveReading

    /** A backup from a newer version of the app, which this one cannot read safely. */
    public data object TooNew : ArchiveReading
}

/**
 * Where backups are kept: a file the player chose, named by its location, such as a content URI. A file that is
 * missing, revoked or cannot be written is expected, and comes back as [BackupError.File]; nothing here throws it.
 */
public interface BackupFiles {
    /** Writes [text] to [location], replacing what it held. */
    public suspend fun write(location: String, text: String): Outcome<Unit, BackupError.File>

    public suspend fun read(location: String): Outcome<String, BackupError.File>
}
