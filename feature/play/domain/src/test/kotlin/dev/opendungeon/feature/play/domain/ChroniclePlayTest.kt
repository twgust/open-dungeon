package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.cover.testing.FakeCoverArtist
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.drafting.ensemble.DefaultPlanTurn
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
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

    private fun test(story: Story = told, block: suspend TestScope.(PlaySession, InMemoryStories) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val repository = InMemoryStories(story)
            val session = DefaultPlaySession(
                backgroundScope,
                repository,
                beats,
                CountingIds("new"),
                FakeDrafter(),
                DefaultStoryCover(InMemoryCovers(), FakeCoverArtist()),
                DefaultPlanTurn { 0 },
                IdleChronicle,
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
}
