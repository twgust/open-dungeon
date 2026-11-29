package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Play's model, followed for the story it opens, and what writing it costs. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayModelsTest {

    private val beats = ScriptedBeats()
    private val drafter = FakeDrafter()

    private fun test(
        story: Story = salt,
        open: StoryId? = salt.id,
        block: suspend TestScope.(PlaySession, InMemoryStories) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val repository = InMemoryStories(story)
        val session =
            DefaultPlaySession(backgroundScope, repository, beats, CountingIds("new"), drafter, KeptLedgers())
        if (open != null) session.start(open)
        block(session, repository)
    }

    private val PlaySession.playing: PlayState get() = assertIs<Play.Playing>(state.value).state

    @Test
    fun `the story's writer is followed once it opens, and named with whose choice it is`() = test { session, _ ->
        assertEquals(listOf(salt.id), drafter.following)
        assertEquals(ModelLine(storyteller.model.name, own = false), session.playing.model)

        drafter.model.value = StoryModel(storyteller, own = true)
        assertEquals(ModelLine(storyteller.model.name, own = true), session.playing.model)
        drafter.model.value = null
        assertNull(session.playing.model)
    }

    @Test
    fun `nothing is followed before a story opens`() = test(open = null) { _, _ ->
        assertEquals(emptyList(), drafter.following)
    }

    @Test
    fun `what each beat cost shows under it, and the story's spend counts what was taken back`() =
        test { session, repository ->
            assertNull(session.playing.cost, "nothing spent, nothing shown")
            session.advance()
            beats.last.written("The tide turns.", BigDecimal("0.004"))
            assertEquals(Cost(lastBeat = BigDecimal("0.004"), story = BigDecimal("0.004")), session.playing.cost)

            session.retry()
            beats.last.written("The tide holds.", BigDecimal("0.003"))
            assertEquals(Cost(lastBeat = BigDecimal("0.007"), story = BigDecimal("0.007")), session.playing.cost)

            session.undo()
            assertEquals(BigDecimal("0.007"), session.playing.cost?.story, "money spent stays spent")
            assertEquals(BigDecimal("0.004"), session.playing.cost?.lastBeat)
            assertEquals(BigDecimal("0.007"), repository.stored().spent)
        }

    @Test
    fun `a write OpenRouter put no price on adds nothing`() = test { session, _ ->
        session.advance()
        beats.last.written("The tide turns.")
        assertNull(session.playing.cost)
    }
}
