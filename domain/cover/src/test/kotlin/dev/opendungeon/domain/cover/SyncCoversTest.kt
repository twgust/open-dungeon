package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.testing.InMemoryStories
import dev.opendungeon.domain.sync.SyncError
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Instant

class SyncCoversTest {

    private val salt = StoryId("salt")
    private val stories = InMemoryStories(story("salt"), story("pines"))

    private fun entry(story: String, hash: String, at: Long) =
        CloudCoverEntry(StoryId(story), hash, Instant.fromEpochSeconds(at)) to hash

    @Test
    fun `sends a cover the cloud lacks and brings one the phone lacks`() = runTest {
        val covers = InMemoryCovers(InMemoryCovers.cover("salt", "salt cover", at = 5))
        val cloud = FakeCloudCovers(entry("pines", "pines cover", at = 7))

        assertIs<Outcome.Success<Unit>>(DefaultSyncCovers(FakeAccount(), cloud, covers, stories).sync())

        assertEquals(listOf(salt), cloud.written)
        assertEquals("pines cover", covers.cover(StoryId("pines")).first()?.hash)
    }

    @Test
    fun `keeps the cover painted last on both sides`() = runTest {
        val covers = InMemoryCovers(InMemoryCovers.cover("salt", "older", at = 5))
        val cloud = FakeCloudCovers(entry("salt", "newer", at = 9))

        DefaultSyncCovers(FakeAccount(), cloud, covers, stories).sync()

        assertEquals("newer", covers.cover(salt).first()?.hash)
        assertEquals(emptyList(), cloud.written)
    }

    @Test
    fun `leaves covers of stories the phone does not have`() = runTest {
        val covers = InMemoryCovers()
        val cloud = FakeCloudCovers(entry("gone", "gone cover", at = 9))

        DefaultSyncCovers(FakeAccount(), cloud, covers, stories).sync()

        assertEquals(emptyMap(), covers.covers.first())
    }

    @Test
    fun `does nothing signed out`() = runTest {
        val result = DefaultSyncCovers(FakeAccount(user = null), FakeCloudCovers(), InMemoryCovers(), stories).sync()
        assertEquals(Outcome.Failure(SyncError.SignedOut), result)
    }
}
