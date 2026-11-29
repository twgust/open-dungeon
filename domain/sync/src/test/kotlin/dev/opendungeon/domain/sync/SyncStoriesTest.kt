package dev.opendungeon.domain.sync

import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.backup.Archive
import dev.opendungeon.domain.backup.ArchiveCodec
import dev.opendungeon.domain.backup.ArchiveReading
import dev.opendungeon.domain.backup.ArchivedStory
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyncStoriesTest {

    private val opening = Beat(BeatId("o"), Beat.Kind.Opening, "Rain.")
    private val salt = Story(StoryId("salt"), StorySetup(), listOf(opening))
    private val linden = Story(StoryId("linden"), StorySetup(), listOf(opening.copy(text = "Snow.")))
    private val dawn = LedgerOp.Scene(OpId("s"), Source.Scraper(opening.id), opening.id, StoryTime("dawn"), emptySet())

    private val cloud = SharedCloud()
    private val codec = TextCodec()

    /** One phone signed in to the shared cloud, with its own stories, log and marks. */
    private inner class Phone(vararg stories: Story, logs: Map<StoryId, List<LedgerOp>> = emptyMap()) {
        val stories = InMemoryStories(*stories)
        val ledgers = InMemoryLedgers(logs)
        val account = Account()
        val marks = Marks()
        val sync = DefaultSyncStories(account, cloud, marks, this.stories, ledgers, codec)

        suspend fun synced(): Synced = (sync.sync() as Outcome.Success).value
    }

    @Test
    fun `a phone sends its stories, and another brings them whole with their logs`() = runTest {
        val first = Phone(salt, linden, logs = mapOf(salt.id to listOf(dawn)))
        assertEquals(Synced(sent = 2), first.synced())
        assertEquals(Synced(), first.synced(), "Nothing changed since")

        val second = Phone()
        assertEquals(Synced(brought = 2), second.synced())
        assertEquals(salt, second.stories.stored(salt.id))
        assertEquals(listOf(dawn), second.ledgers.stored(salt.id))
        assertEquals(Synced(), second.synced())
    }

    @Test
    fun `play on one phone reaches the other, over what it had`() = runTest {
        val first = Phone(salt)
        val second = Phone()
        first.synced()
        second.synced()

        val played = salt.copy(beats = salt.beats + Beat(BeatId("t"), Beat.Kind.Turn, "I wait."))
        first.stories.save(played)
        assertEquals(Synced(sent = 1), first.synced())
        assertEquals(Synced(brought = 1), second.synced())
        assertEquals(played.beats, second.stories.stored(salt.id)!!.beats)
    }

    @Test
    fun `a story taken off one phone goes to the other's trash, and brought back it is sent again`() = runTest {
        val first = Phone(salt)
        val second = Phone()
        first.synced()
        second.synced()

        first.stories.trash(salt.id)
        assertEquals(Synced(removed = 1), first.synced())
        assertEquals(Synced(removed = 1), second.synced())
        assertTrue(second.stories.isTrashed(salt.id))

        first.stories.restore(salt.id)
        assertEquals(Synced(sent = 1), first.synced())
        assertEquals(Synced(brought = 1), second.synced())
        assertEquals(false, second.stories.isTrashed(salt.id))
    }

    @Test
    fun `a story played on both phones apart keeps the one played last and sets the other aside`() = runTest {
        val first = Phone(salt)
        val second = Phone()
        first.synced()
        second.synced()

        val here = salt.copy(guide = "Here.")
        val there = salt.copy(guide = "There.")
        first.stories.save(here)
        second.stories.save(there)
        second.stories.save(there.copy(guide = "There, later."))
        first.synced()

        assertEquals(Synced(sent = 1, conflicts = 1), second.synced(), "The second phone played it last")
        assertEquals("Here.", codec.read(cloud.aside.single()).story.guide)
        assertEquals(Synced(brought = 1), first.synced())
        assertEquals("There, later.", first.stories.stored(salt.id)!!.guide)
    }

    @Test
    fun `nothing syncs signed out or with no cloud, and signing out forgets what was in step`() = runTest {
        val phone = Phone(salt)
        phone.account.user.value = null
        assertEquals(Outcome.Failure(SyncError.SignedOut), phone.sync.sync())

        phone.account.user.value = CloudUser("me", null)
        phone.synced()
        assertEquals(Outcome.Success(Unit), phone.sync.signOut())
        assertEquals(null, phone.account.user.value)
        assertTrue(phone.marks.marks.isEmpty())

        phone.account.configured = false
        assertEquals(Outcome.Failure(SyncError.NotSetUp), phone.sync.sync())
    }

    @Test
    fun `marks that cannot be forgotten keep an account from signing in, and fail a sign out`() = runTest {
        val phone = Phone(salt)
        phone.synced()
        phone.marks.broken = true

        assertEquals(Outcome.Failure(SyncError.Storage(StorageError.Full)), phone.sync.signOut())
        assertEquals(null, phone.account.user.value, "Signed out all the same")
        assertEquals(
            Outcome.Failure(SyncError.Storage(StorageError.Full)),
            phone.sync.signIn(AccountCredential("token")),
        )
        assertEquals(null, phone.account.user.value, "Never signed in over another account's marks")

        phone.marks.broken = false
        assertEquals(Outcome.Success(CloudUser("me", null)), phone.sync.signIn(AccountCredential("token")))
        assertTrue(phone.marks.marks.isEmpty())
    }

    @Test
    fun `marks that cannot be read or written fail the sync`() = runTest {
        val phone = Phone(salt)
        phone.marks.broken = true
        assertEquals(Outcome.Failure(SyncError.Storage(StorageError.Full)), phone.sync.sync())
    }

    private class Account : CloudAccount {
        override var configured = true
        override val user = MutableStateFlow<CloudUser?>(CloudUser("me", "me@example.com"))

        override suspend fun signIn(credential: AccountCredential): Outcome<CloudUser, SyncError> =
            Outcome.Success(CloudUser("me", null).also { user.value = it })

        override suspend fun signOut() {
            user.value = null
        }
    }

    /** The cloud both phones share. */
    private class SharedCloud : CloudStories {
        val records = mutableMapOf<StoryId, CloudCopy?>()
        val aside = mutableListOf<String>()

        override suspend fun entries(user: CloudUser) =
            Outcome.Success(records.map { (id, copy) -> CloudEntry(id, copy?.hash) })

        override suspend fun read(user: CloudUser, story: StoryId) = Outcome.Success(records[story])

        override suspend fun write(user: CloudUser, story: StoryId, copy: CloudCopy): Outcome<Unit, SyncError> {
            records[story] = copy
            return Outcome.Success(Unit)
        }

        override suspend fun bury(user: CloudUser, story: StoryId): Outcome<Unit, SyncError> {
            records[story] = null
            return Outcome.Success(Unit)
        }

        override suspend fun setAside(user: CloudUser, story: StoryId, copy: CloudCopy): Outcome<Unit, SyncError> {
            aside += copy.text
            return Outcome.Success(Unit)
        }
    }

    /** [broken] makes every read and write fail the way a full or locked database does. */
    private class Marks : SyncMarks {
        val marks = mutableMapOf<StoryId, String>()
        var broken = false

        override suspend fun all(): Outcome<Map<StoryId, String>, StorageError> = stored { marks.toMap() }

        override suspend fun mark(story: StoryId, hash: String): Outcome<Unit, StorageError> = stored {
            marks[story] = hash
        }

        override suspend fun forget(story: StoryId): Outcome<Unit, StorageError> = stored { marks -= story }

        override suspend fun clear(): Outcome<Unit, StorageError> = stored { marks.clear() }

        private inline fun <T> stored(block: () -> T): Outcome<T, StorageError> =
            if (broken) Outcome.Failure(StorageError.Full) else Outcome.Success(block())
    }

    /** Stories as their own text, so the same story is always the same text, without a format. */
    private class TextCodec : ArchiveCodec {
        private val read = mutableMapOf<String, ArchivedStory>()

        fun read(text: String): ArchivedStory = read.getValue(text)

        override fun encodeStory(story: ArchivedStory): String = story.toString().also { read[it] = story }

        override fun decodeStory(text: String): ArchivedStory? = read[text]

        override fun encode(archive: Archive): String = error("Sync encodes stories one by one")

        override fun decode(text: String): ArchiveReading = error("Sync decodes stories one by one")
    }
}
