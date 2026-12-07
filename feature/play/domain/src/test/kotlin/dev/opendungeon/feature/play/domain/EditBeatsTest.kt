package dev.opendungeon.feature.play.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.cover.testing.FakeCoverArtist
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.ensemble.DefaultPlanTurn
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.domain.story.Unsent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Editing beats in place: opening one, saving an edit, deleting a beat, and when editing waits. */
@OptIn(ExperimentalCoroutinesApi::class)
class EditBeatsTest {

    private val beats = ScriptedBeats()
    private val covers = InMemoryCovers()
    private val artist = FakeCoverArtist()

    private fun test(
        story: Story = salt,
        open: StoryId? = salt.id,
        block: suspend TestScope.(PlaySession, InMemoryStories) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val repository = InMemoryStories(story)
        val session =
            DefaultPlaySession(
                backgroundScope,
                repository,
                beats,
                CountingIds("new"),
                FakeDrafter(),
                DefaultStoryCover(covers, artist),
                DefaultPlanTurn { 0 },
                IdleChronicle,
                KeptTunings(),
            )
        if (open != null) session.start(open)
        block(session, repository)
    }

    private val PlaySession.playing: PlayState get() = assertIs<Play.Playing>(state.value).state

    private val PlayState.texts: List<String> get() = beats.map(PlayBeat::text)

    @Test
    fun `tapping a beat opens it in place and saves the edit`() = test { session, repository ->
        session.editBeat(turn.id)
        val open = session.playing
        assertEquals(
            ComposerState(
                ComposerState.Kind.Edit,
                turn.text,
                Story.MAX_BEAT_LENGTH,
                deletable = true,
                rewindable = 0..turn.text.length,
            ),
            open.composer,
        )
        assertEquals(
            listOf(PlayBeat.Look.Faded, PlayBeat.Look.Editing, PlayBeat.Look.Faded),
            open.beats.map(PlayBeat::look),
        )
        assertEquals(Primary.Submit(SubmitAction.Save, enabled = false), open.primary)

        session.typeNote("  You take the key.  ")
        session.submit()
        val saved = session.playing
        assertEquals("You take the key.", saved.texts[1])
        assertEquals(Status.Changed(Status.Change.EditSaved), saved.status)
        assertEquals("You take the key.", repository.stored().beats[1].text)

        session.undo()
        assertEquals(turn.text, session.playing.texts[1])
        assertEquals(turn.text, repository.stored().beats[1].text)
    }

    @Test
    fun `emptying a beat deletes it, and undo brings it back`() = test { session, _ ->
        session.editBeat(turn.id)
        session.typeNote("  ")
        assertEquals(Primary.Submit(SubmitAction.DeleteBeat, enabled = true), session.playing.primary)
        session.submit()
        assertEquals(listOf(opening.text, narration.text), session.playing.texts)
        assertEquals(Status.Changed(Status.Change.BeatDeleted), session.playing.status)

        session.undo()
        assertEquals(salt.beats.map(Beat::text), session.playing.texts)
    }

    @Test
    fun `a beat open for editing is deleted in one act, whatever its edit holds, and undo brings it back`() =
        test { session, repository ->
            session.editBeat(turn.id)
            session.typeNote("Half an edit")
            session.deleteBeat()

            assertEquals(listOf(opening.text, narration.text), session.playing.texts)
            assertEquals(listOf(opening.text, narration.text), repository.stored().beats.map(Beat::text))
            assertEquals(Status.Changed(Status.Change.BeatDeleted), session.playing.status)
            assertEquals(null, session.playing.composer)

            session.undo()
            assertEquals(salt.beats.map(Beat::text), session.playing.texts)
        }

    @Test
    fun `the only beat is not offered for deleting, and asking does nothing`() =
        test(salt.copy(beats = listOf(opening))) { session, _ ->
            session.editBeat(opening.id)
            assertEquals(false, session.playing.composer?.deletable)

            session.deleteBeat()
            assertEquals(listOf(opening.text), session.playing.texts)
        }

    @Test
    fun `rewinding to the caret keeps the words before it, as edited, and takes out every beat after`() =
        test { session, repository ->
            session.editBeat(turn.id)
            session.typeNote("You lay your hand on the iron key.")
            session.rewindTo("You lay your hand".length)

            val kept = listOf(opening.text, "You lay your hand")
            assertEquals(kept, session.playing.texts)
            assertEquals(kept, repository.stored().beats.map(Beat::text))
            assertEquals(Status.Changed(Status.Change.RewoundTo), session.playing.status)
            assertNull(session.playing.composer)

            session.undo()
            assertEquals(salt.beats.map(Beat::text), session.playing.texts)
            assertNull(session.playing.composer)
        }

    @Test
    fun `rewinding to the start of a later beat takes it out whole`() = test { session, _ ->
        session.editBeat(turn.id)
        session.rewindTo(0)
        assertEquals(listOf(opening.text), session.playing.texts)
    }

    @Test
    fun `rewinding is offered wherever it takes something out and leaves the story a beat`() = test { session, _ ->
        session.editBeat(opening.id)
        assertEquals(1..opening.text.length, session.playing.composer?.rewindable)

        session.cancel()
        session.editBeat(narration.id)
        assertEquals(0..<narration.text.length, session.playing.composer?.rewindable)
    }

    @Test
    fun `rewinding where it is not offered does nothing`() = test { session, _ ->
        session.editBeat(narration.id)
        session.rewindTo(narration.text.length)
        assertEquals(salt.beats.map(Beat::text), session.playing.texts)

        session.cancel()
        session.editBeat(opening.id)
        session.rewindTo(0)
        assertEquals(salt.beats.map(Beat::text), session.playing.texts)
    }

    @Test
    fun `rewinding needs a beat open for editing`() = test { session, _ ->
        session.rewindTo(0)
        assertEquals(salt.beats.map(Beat::text), session.playing.texts)
    }

    @Test
    fun `the only beat cannot be deleted`() = test(salt.copy(beats = listOf(opening))) { session, _ ->
        session.editBeat(opening.id)
        session.typeNote("")
        assertEquals(Primary.Submit(SubmitAction.DeleteBeat, enabled = false), session.playing.primary)
        session.submit()
        assertEquals(listOf(opening.text), session.playing.texts)
    }

    @Test
    fun `another beat waits while an edit has changes, but not while it has none`() = test { session, _ ->
        session.editBeat(turn.id)
        session.editBeat(opening.id)
        assertEquals(Composer.Edit(opening.id, opening.text).text, session.playing.composer?.text)

        session.typeNote("Snow falls.")
        session.outcomes.test {
            session.editBeat(narration.id)
            assertEquals(PlayOutcome.Refused(Refusal.FinishEditFirst), awaitItem())
        }
        assertEquals("Snow falls.", session.playing.composer?.text)
    }

    @Test
    fun `beats cannot be edited while a model writes`() = test { session, _ ->
        session.advance()
        session.outcomes.test {
            session.editBeat(turn.id)
            assertEquals(PlayOutcome.Refused(Refusal.StopFirst), awaitItem())
        }
        assertNull(session.playing.composer)
    }

    @Test
    fun `rewinding takes the last beat back, a step at a time, and undo brings it back`() = test {
        session,
        repository,
        ->
        assertTrue(session.playing.rewindOffered)

        session.rewind()
        assertEquals(listOf(opening.text, turn.text), session.playing.texts)
        assertEquals(Status.Changed(Status.Change.Rewound), session.playing.status)
        session.rewind()
        assertEquals(listOf(opening.text), repository.stored().beats.map(Beat::text))

        session.undo()
        assertEquals(listOf(opening.text, turn.text), session.playing.texts)
    }

    @Test
    fun `going on right after a rewind writes a new beat, and never brings back the one rewound`() = test {
        session,
        _,
        ->
        val all = session.playing.texts
        session.rewind()

        session.advance()

        assertEquals(BeatAsk.Next(guide = null), beats.last.ask)
        assertEquals(all.dropLast(1), beats.last.story.beats.map(Beat::text))
    }

    @Test
    fun `the only beat is never rewound`() = test(salt.copy(beats = listOf(opening))) { session, _ ->
        assertFalse(session.playing.rewindOffered)

        session.rewind()
        assertEquals(listOf(opening.text), session.playing.texts)
    }
}
