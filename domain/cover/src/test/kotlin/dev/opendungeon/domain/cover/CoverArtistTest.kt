package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.story.DefaultSentenceBuilder
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class CoverArtistTest {

    private val salt = StoryId("salt")
    private val now = Instant.fromEpochSeconds(500)
    private val painter = FakePainter()

    private fun TestScope.artist(covers: InMemoryCovers = InMemoryCovers()) = DefaultCoverArtist(
        scope = backgroundScope,
        stories = InMemoryStories(story("salt", premise = "A night shift that never ends.")),
        covers = covers,
        models = FakeModels("a/painter"),
        painter = painter,
        sentences = DefaultSentenceBuilder(),
        clock = object : Clock {
            override fun now() = now
        },
    )

    @Test
    fun `paints a story with no cover and keeps it`() = runTest {
        val covers = InMemoryCovers()
        artist(covers).ensure(salt)
        runCurrent()

        val cover = covers.cover(salt).first()
        assertEquals("painting 1", cover?.hash)
        assertEquals(now, cover?.paintedAt)
        val (model, prompt) = painter.prompts.single()
        assertEquals(ModelId("a/painter"), model)
        assertTrue("A night shift that never ends." in prompt)
    }

    @Test
    fun `leaves a story that has a cover, unless asked to paint it anew`() = runTest {
        val covers = InMemoryCovers(InMemoryCovers.cover("salt", "old", at = 1))
        val artist = artist(covers)
        artist.ensure(salt)
        runCurrent()
        assertTrue(painter.prompts.isEmpty())

        artist.repaint(salt)
        runCurrent()
        assertEquals("painting 1", covers.cover(salt).first()?.hash)
    }

    @Test
    fun `paints one story once at a time`() = runTest {
        painter.hold = CompletableDeferred()
        val artist = artist()
        artist.ensure(salt)
        runCurrent()
        artist.repaint(salt)
        runCurrent()
        assertEquals(mapOf(salt to CoverWork.Painting), artist.work.value)

        painter.hold?.complete(Unit)
        runCurrent()
        assertEquals(1, painter.prompts.size)
        assertEquals(emptyMap(), artist.work.value)
    }

    @Test
    fun `says why a painting failed and keeps nothing`() = runTest {
        painter.failWith = DataError.Network
        val covers = InMemoryCovers()
        val artist = artist(covers)
        artist.ensure(salt)
        runCurrent()

        assertEquals(
            mapOf(salt to CoverWork.Failed(CoverFailure.Paint(salt, DataError.Network))),
            artist.work.value,
        )
        assertEquals(null, covers.cover(salt).first())
    }
}
