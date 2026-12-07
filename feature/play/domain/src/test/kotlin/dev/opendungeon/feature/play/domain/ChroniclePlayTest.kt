package dev.opendungeon.feature.play.domain

import app.cash.turbine.test
import dev.opendungeon.domain.cover.testing.FakeCoverArtist
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.drafting.chronicle.KeepChronicle
import dev.opendungeon.domain.drafting.ensemble.DefaultPlanTurn
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class ChroniclePlayTest {

    private val read = Passage(
        PassageId("p"),
        listOf("Skippa found a rabbit hybrid."),
        listOf(opening.id),
        Passage.fingerprintOf(listOf(opening)),
    )
    private val quiet = Passage(
        PassageId("q"),
        emptyList(),
        listOf(turn.id),
        Passage.fingerprintOf(listOf(turn)),
    )
    private val told = salt.copy(chronicle = Chronicle(listOf(read, quiet)))
    private val beats = ScriptedBeats()

    private fun test(
        story: Story = told,
        chronicle: KeepChronicle = IdleChronicle,
        block: suspend TestScope.(PlaySession, InMemoryStories) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val repository = InMemoryStories(story)
        val session = DefaultPlaySession(
            backgroundScope,
            repository,
            beats,
            CountingIds("new"),
            FakeDrafter(),
            DefaultStoryCover(InMemoryCovers(), FakeCoverArtist()),
            DefaultPlanTurn { 0 },
            chronicle,
            KeptTunings(),
        )
        session.start(story.id)
        block(session, repository)
    }

    private val PlaySession.playing: PlayState get() = assertIs<Play.Playing>(state.value).state

    @Test
    fun `what has happened shows by passage, those with lines`() = test { session, _ ->
        assertEquals(listOf(read), session.playing.chronicle)
    }

    @Test
    fun `lines kept in the background reach the narrator, and a save never undoes them`() = test {
        session,
        repository,
        ->
        repository.editChronicle(told.id, remove = listOf(read.id))
        session.typeTurn("I wait.")
        session.advance()

        assertEquals(Chronicle(listOf(quiet)), beats.last.story.chronicle)
        assertEquals(listOf(quiet), repository.stored().chronicle.passages)
        assertEquals(emptyList(), session.playing.chronicle)
    }

    @Test
    fun `a chronicle that throws is reported, and the story stays open and playable`() = test(
        chronicle = FailingChronicle,
    ) { session, _ ->
        session.outcomes.test {
            val failed = assertIs<PlayOutcome.Failed>(awaitItem())
            assertIs<IllegalStateException>(assertIs<PlayFailure.Unexpected>(failed.failure).cause)
        }
        session.typeTurn("I wait.")
        session.advance()
        beats.last.written("Rain.")

        assertEquals("Rain.", session.playing.beats.last().text)
    }
}

/** A chronicle with a bug in it: it throws as soon as the story opens. */
private object FailingChronicle : KeepChronicle {
    override suspend fun invoke(story: StoryId) = error("A chronicle bug")
}
