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

/** Play's rules: opening a story, writing beats, notes, edits, stopping, undo, failures and leaving. */
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultPlaySessionTest {

    private val beats = ScriptedBeats()
    private val covers = InMemoryCovers()
    private val artist = FakeCoverArtist()
    private val drafter = FakeDrafter()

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
                drafter,
                DefaultStoryCover(covers, artist),
                DefaultPlanTurn { 0 },
            )
        if (open != null) session.start(open)
        block(session, repository)
    }

    private val PlaySession.playing: PlayState get() = assertIs<Play.Playing>(state.value).state

    private val PlayState.texts: List<String> get() = beats.map(PlayBeat::text)

    // Opening

    @Test
    fun `opens the story with its beats and offers Continue`() = test { session, _ ->
        val state = session.playing
        assertEquals(salt.beats.map(Beat::text), state.texts)
        assertEquals(Primary.Advance(sends = false), state.primary)
        assertEquals(Secondary.Guide(replacing = false, enabled = true), state.secondary)
        assertTrue(state.retryOffered)
        assertTrue(state.turn.enabled)
        assertNull(state.status)
    }

    @Test
    fun `a story that is gone says so`() = test(open = null) { session, _ ->
        session.start(StoryId("gone"))
        assertEquals(Play.Missing, session.state.value)
    }

    @Test
    fun `a story that cannot be read can be opened again`() = test(open = null) { session, repository ->
        repository.failReads = 1
        session.start(salt.id)
        assertEquals(Play.Unreadable(StorageError.Full), session.state.value)

        session.start(salt.id)
        assertEquals(salt.beats.size, session.playing.beats.size)
    }

    @Test
    fun `opening again once open changes nothing`() = test { session, repository ->
        session.typeTurn("I wait.")
        repository.byId.value += salt.id to salt.copy(beats = listOf(opening))
        session.start(salt.id)
        assertEquals("I wait.", session.playing.turn.text)
        assertEquals(3, session.playing.beats.size)
    }

    @Test
    fun `retry is offered only after a beat a model wrote`() = test(salt.copy(beats = listOf(opening, turn))) {
        session,
        _,
        ->
        assertFalse(session.playing.retryOffered)
        session.retry()
        session.openReason()
        assertTrue(beats.runs.isEmpty())
        assertNull(session.playing.composer)
    }

    // Continue and Send

    @Test
    fun `continue writes the next beat, streaming it, and keeps it`() = test { session, repository ->
        session.advance()
        val asked = session.playing
        assertEquals(Writing(again = false, text = null), asked.writing)
        assertEquals(Primary.Stop, asked.primary)
        assertEquals(Status.Writing(again = false), asked.status)
        assertFalse(asked.turn.enabled)
        assertFalse(asked.retryOffered)
        assertEquals(Secondary.Guide(replacing = false, enabled = false), asked.secondary)
        assertEquals(BeatAsk.Next(guide = null), beats.last.ask)

        beats.last.writing("The key")
        assertEquals("The key", session.playing.writing?.text)

        beats.last.written("The key is cold now.")
        val done = session.playing
        assertNull(done.writing)
        assertEquals("The key is cold now.", done.texts.last())
        assertEquals(Beat.Kind.Narration, done.beats.last().kind)
        assertEquals(Status.Changed(Status.Change.Added), done.status)
        assertEquals(done.texts, repository.stored().beats.map(Beat::text))
    }

    @Test
    fun `once a beat is kept, the next is prepared from the story as it now stands`() = test { session, _ ->
        session.advance()
        assertTrue(beats.prepared.isEmpty(), "Nothing is prepared while a beat is being written")

        beats.last.written("The key is cold now.")

        assertEquals(session.playing.texts, beats.prepared.single().beats.map(Beat::text))
    }

    @Test
    fun `send puts the turn in the story at once and clears the field`() = test { session, repository ->
        session.typeTurn("  “And if I don’t go?”  ")
        assertEquals(Primary.Advance(sends = true), session.playing.primary)

        session.advance()
        val asked = session.playing
        assertEquals("“And if I don’t go?”", asked.texts.last())
        assertEquals(Beat.Kind.Turn, asked.beats.last().kind)
        assertEquals("", asked.turn.text)
        assertEquals("“And if I don’t go?”", beats.last.story.beats.last().text)

        beats.last.written("Then don’t.")
        assertEquals(listOf("“And if I don’t go?”", "Then don’t."), session.playing.texts.takeLast(2))
        assertEquals("", repository.stored().unsent.turn)
    }

    @Test
    fun `a turn goes as the player meant it, and the mode stays for the next turn and is saved`() =
        test { session, repository ->
            session.chooseMode(TurnMode.Say)
            assertEquals(TurnMode.Say, session.playing.turn.mode)

            session.typeTurn("Where were you?")
            session.advance()
            assertEquals(TurnMode.Say, session.playing.beats.last().mode)
            assertEquals(TurnMode.Say, beats.last.story.beats.last().mode)

            beats.last.written("Out.")
            assertEquals(TurnMode.Say, session.playing.turn.mode)
            assertEquals(TurnMode.Do, session.playing.beats.last().mode, "a beat a model wrote has no mode of its own")
            val stored = repository.stored()
            assertEquals(TurnMode.Say, stored.unsent.mode)
            assertEquals(TurnMode.Say, stored.beats.single { it.text == "Where were you?" }.mode)
        }

    @Test
    fun `the style holds for every beat until changed, and a blank note is none`() = test { session, repository ->
        val style =
            StoryStyle(StoryStyle.Length.Short, "  Keep it wet. ", context = 16_000)
        session.setStyle(style)
        assertEquals(style.copy(note = "Keep it wet."), session.playing.style)
        assertEquals(style.copy(note = "Keep it wet."), repository.stored().style)

        session.advance()
        assertEquals(style.copy(note = "Keep it wet."), beats.last.story.style)
        beats.last.written("Rain.")
        session.advance()
        assertEquals(StoryStyle.Length.Short, beats.last.story.style.length, "not used once, like a direction")

        beats.last.written("More rain.")
        session.setStyle(style.copy(note = "   "))
        assertNull(session.playing.style.note)
    }

    @Test
    fun `a turn of only spaces sends nothing but asks for the next beat`() = test { session, _ ->
        session.typeTurn("   ")
        assertEquals(Primary.Advance(sends = false), session.playing.primary)
        session.advance()
        assertEquals(salt.beats.size, beats.last.story.beats.size)
    }

    @Test
    fun `a double tap on Continue writes one beat`() = test { session, _ ->
        session.advance()
        session.advance()
        session.retry()
        assertEquals(1, beats.runs.size)
    }

    @Test
    fun `a failed beat puts the turn back, changes nothing, and can be asked again`() = test { session, repository ->
        session.typeTurn("I run.")
        session.advance()
        beats.last.failed(DraftingError.Generation(GenerationError.Interrupted))

        val failed = session.playing
        assertEquals(salt.beats.map(Beat::text), failed.texts)
        assertEquals("I run.", failed.turn.text)
        assertEquals(
            Status.Failed(again = false, DraftingError.Generation(GenerationError.Interrupted), Status.Fix.TryAgain),
            failed.status,
        )
        assertEquals(salt.beats, repository.stored().beats)

        session.tryAgain()
        assertEquals("I run.", beats.last.story.beats.last().text)
        beats.last.written("You run.")
        assertEquals(listOf("I run.", "You run."), session.playing.texts.takeLast(2))
    }

    @Test
    fun `with no model, asking fails at once and offers to choose one`() = test { session, _ ->
        drafter.model.value = null
        session.typeTurn("I run.")
        session.advance()
        val failed = session.playing
        assertTrue(beats.runs.isEmpty())
        assertEquals(Status.Failed(again = false, DraftingError.NoModel, Status.Fix.ChooseModel), failed.status)
        assertEquals("I run.", failed.turn.text)
        assertNull(failed.writing)
    }

    @Test
    fun `no provider for the settings offers another model`() = test { session, _ ->
        session.advance()
        beats.last.failed(DraftingError.Generation(GenerationError.NoProvider))
        assertEquals(Status.Fix.ChooseModel, assertIs<Status.Failed>(session.playing.status).fix)
    }

    @Test
    fun `dismissing a failure leaves the story as it is`() = test { session, _ ->
        session.advance()
        beats.last.failed(DraftingError.Unusable)
        session.dismissFailure()
        assertNull(session.playing.status)
        session.tryAgain()
        assertEquals(1, beats.runs.size)
    }

    @Test
    fun `a beat that cannot be saved is taken back and reported`() = test { session, repository ->
        session.typeTurn("I run.")
        session.outcomes.test {
            session.advance()
            repository.failSaves = 1
            beats.last.written("You run.")
            assertEquals(PlayOutcome.Failed(PlayFailure.Storage(StorageError.Full)), awaitItem())
        }
        val state = session.playing
        assertEquals(salt.beats.map(Beat::text), state.texts)
        assertEquals("I run.", state.turn.text)
        assertNull(state.status)
    }

    // Retry

    @Test
    fun `retry writes the last beat again in its place`() = test { session, repository ->
        session.retry()
        val asked = session.playing
        assertEquals(PlayBeat.Look.Rewritten, asked.beats.last().look)
        assertEquals(Writing(again = true, text = null), asked.writing)
        assertEquals(Status.Writing(again = true), asked.status)
        assertEquals(BeatAsk.Again(guide = null, reason = null), beats.last.ask)

        beats.last.written("Maren laughs once.")
        val done = session.playing
        assertEquals(listOf(opening.text, turn.text, "Maren laughs once."), done.texts)
        assertEquals(narration.id, done.beats.last().id)
        assertEquals(Status.Changed(Status.Change.Rewritten), done.status)
        assertEquals("Maren laughs once.", repository.stored().beats.last().text)
    }

    @Test
    fun `writing it again takes a direction and passes it on`() = test { session, _ ->
        session.openReason()
        val open = session.playing
        assertEquals(ComposerState(ComposerState.Kind.Reason, "", Story.MAX_NOTE_LENGTH), open.composer)
        assertEquals(Primary.Submit(SubmitAction.Retry, enabled = true), open.primary)
        assertEquals(Secondary.Cancel, open.secondary)
        assertEquals(
            listOf(PlayBeat.Look.Faded, PlayBeat.Look.Faded, PlayBeat.Look.Plain),
            open.beats.map(PlayBeat::look),
        )
        assertFalse(open.retryOffered)

        session.typeNote(" Lisa answers directly, only dialogue. ")
        session.submit()
        assertEquals(BeatAsk.Again(guide = null, reason = "Lisa answers directly, only dialogue."), beats.last.ask)
        assertNull(session.playing.composer)
    }

    @Test
    fun `writing it again with no direction is a fresh take`() = test { session, _ ->
        session.openReason()
        session.typeNote("   ")
        session.submit()

        assertEquals(BeatAsk.Again(guide = null, reason = null), beats.last.ask)
        assertNull(session.playing.composer)
    }

    @Test
    fun `a failed retry with a reason can be asked again with the same reason`() = test { session, _ ->
        session.openReason()
        session.typeNote("Too neat.")
        session.submit()
        beats.last.failed(DraftingError.Unusable)
        assertEquals(Status.Failed(again = true, DraftingError.Unusable, Status.Fix.TryAgain), session.playing.status)
        assertEquals(narration.text, session.playing.texts.last())

        session.tryAgain()
        assertEquals(BeatAsk.Again(guide = null, reason = "Too neat."), beats.last.ask)
    }

    // Guide

    @Test
    fun `sending a guide writes the next beat with it at once, and the beat keeps it`() = test { session, repository ->
        session.openGuide()
        assertEquals(Primary.Submit(SubmitAction.SendGuide, enabled = false), session.playing.primary)
        session.typeNote(" Maren lies. ")
        assertEquals(Primary.Submit(SubmitAction.SendGuide, enabled = true), session.playing.primary)
        session.submit()

        assertEquals(BeatAsk.Next(guide = "Maren lies."), beats.last.ask)
        assertNull(session.playing.composer)
        assertNull(session.playing.guide)
        beats.last.written("Forty coins, not thirty.")
        assertNull(repository.stored().guide)
        assertEquals("Maren lies.", repository.stored().beats.last().guide)
    }

    @Test
    fun `writing a guided beat again keeps its guide`() = test { session, repository ->
        session.openGuide()
        session.typeNote("Maren lies.")
        session.submit()
        beats.last.written("Forty coins, not thirty.")

        session.retry()
        assertEquals(BeatAsk.Again(guide = "Maren lies.", reason = null), beats.last.ask)
        beats.last.written("Fifty, and not a coin less.")
        assertEquals("Maren lies.", repository.stored().beats.last().guide)
    }

    @Test
    fun `a guide is sent with the turn typed before it`() = test { session, _ ->
        session.typeTurn("I offer thirty coins")
        session.openGuide()
        session.typeNote("Maren lies.")
        session.submit()

        assertEquals(BeatAsk.Next(guide = "Maren lies."), beats.last.ask)
        assertEquals("I offer thirty coins", beats.last.story.beats.last().text)
    }

    @Test
    fun `taking back a guided beat brings its guide back`() = test { session, _ ->
        session.openGuide()
        session.typeNote("Maren lies.")
        session.submit()
        beats.last.written("Forty coins, not thirty.")

        session.undo()
        assertEquals("Maren lies.", session.playing.guide)
        assertEquals(Secondary.Guide(replacing = true, enabled = true), session.playing.secondary)
    }

    @Test
    fun `a guide also steers Retry`() = test(salt.copy(guide = "Keep it in the rain.")) { session, _ ->
        session.retry()
        assertEquals(BeatAsk.Again(guide = "Keep it in the rain.", reason = null), beats.last.ask)
    }

    @Test
    fun `a failed beat keeps the guide for the next try`() = test(salt.copy(guide = "Maren lies.")) {
        session,
        repository,
        ->
        session.advance()
        beats.last.failed(DraftingError.Unusable)
        assertEquals("Maren lies.", session.playing.guide)
        assertEquals("Maren lies.", repository.stored().guide)
    }

    @Test
    fun `a kept guide opens with its words and sends, changed or not`() = test(salt.copy(guide = "Maren lies.")) {
        session,
        _,
        ->
        session.openGuide()
        val open = session.playing
        assertEquals("Maren lies.", open.composer?.text)
        assertNull(open.guide)
        assertEquals(Primary.Submit(SubmitAction.SendGuide, enabled = true), open.primary)

        session.typeNote("Maren tells the truth.")
        session.submit()
        assertEquals(BeatAsk.Next(guide = "Maren tells the truth."), beats.last.ask)
    }

    @Test
    fun `a guide can be taken back`() = test(salt.copy(guide = "Maren lies.")) { session, repository ->
        session.removeGuide()
        assertNull(session.playing.guide)
        assertNull(repository.stored().guide)
    }

    @Test
    fun `cancel closes a note and keeps nothing of it`() = test { session, _ ->
        session.openGuide()
        session.typeNote("Maren lies.")
        session.cancel()
        val state = session.playing
        assertNull(state.composer)
        assertNull(state.guide)
        assertEquals(Primary.Advance(sends = false), state.primary)
    }

    // Stop and undo

    @Test
    fun `stop keeps what was written, and undo takes it back`() = test { session, repository ->
        session.typeTurn("I wait.")
        session.advance()
        beats.last.writing("You hear her boots")
        session.stop()

        val stopped = session.playing
        assertTrue(beats.last.cancelled)
        assertEquals("You hear her boots", stopped.texts.last())
        assertEquals(Status.Changed(Status.Change.Stopped), stopped.status)
        assertEquals("You hear her boots", repository.stored().beats.last().text)

        session.undo()
        val undone = session.playing
        assertEquals(salt.beats.map(Beat::text), undone.texts)
        assertEquals("I wait.", undone.turn.text)
        assertEquals(Status.Changed(Status.Change.Undone), undone.status)
        assertEquals(History(undo = false, redo = true), undone.history)
    }

    @Test
    fun `stop before the first words puts everything back`() = test { session, _ ->
        session.typeTurn("I wait.")
        session.advance()
        session.stop()
        val state = session.playing
        assertEquals(salt.beats.map(Beat::text), state.texts)
        assertEquals("I wait.", state.turn.text)
        assertNull(state.writing)
    }

    @Test
    fun `words that arrive after stopping are dropped`() = test { session, _ ->
        session.advance()
        val run = beats.last
        run.writing("Late")
        session.stop()
        run.written("Late words")
        assertEquals("Late", session.playing.texts.last())
    }

    @Test
    fun `typing a turn keeps the way back, and taking a beat back keeps what is typed`() = test { session, _ ->
        session.typeTurn("I wait.")
        session.advance()
        beats.last.written("The key is cold.")
        session.typeTurn("I pocket it.")
        assertNull(session.playing.status, "what changed is said only while the story is as it left it")
        assertEquals(History(undo = true, redo = false), session.playing.history)

        session.undo()

        assertEquals(salt.beats.map(Beat::text), session.playing.texts)
        assertEquals("I pocket it.", session.playing.turn.text, "the turn typed since is not lost")
    }

    @Test
    fun `changes are taken back one by one, and made again until a new change`() = test { session, repository ->
        session.advance()
        beats.last.written("The key is cold.")
        session.editBeat(opening.id)
        session.typeNote("Snow falls.")
        session.submit()
        val edited = session.playing.texts

        session.undo()
        assertEquals(opening.text, session.playing.texts.first())
        session.undo()
        assertEquals(salt.beats.map(Beat::text), session.playing.texts)
        assertEquals(salt.beats.map(Beat::text), repository.stored().beats.map(Beat::text))
        assertEquals(History(undo = false, redo = true), session.playing.history)

        session.redo()
        session.redo()
        assertEquals(edited, session.playing.texts)
        assertEquals(Status.Changed(Status.Change.Redone), session.playing.status)

        session.undo()
        session.editBeat(narration.id)
        session.typeNote("The door is shut.")
        session.submit()
        assertEquals(History(undo = true, redo = false), session.playing.history, "a new change forgets the rest")
    }

    @Test
    fun `writing the last beat again keeps each version, to look through and to write past`() =
        test { session, repository ->
            session.retry()
            beats.last.written("The water is cold.")
            assertEquals(Versions(shown = 2, count = 2), session.playing.versions)

            session.previousVersion()
            assertEquals(narration.text, session.playing.texts.last())
            assertEquals(Versions(shown = 1, count = 2), session.playing.versions)
            assertEquals(Status.Changed(Status.Change.VersionShown), session.playing.status)
            assertEquals(narration.text, repository.stored().beats.last().text)
            session.previousVersion()
            assertEquals(Versions(shown = 1, count = 2), session.playing.versions, "there is none before the first")

            session.nextVersion()
            assertEquals("The water is cold.", session.playing.texts.last())
            session.nextVersion()
            assertEquals(2, beats.runs.size, "past the newest, another is written")
            beats.last.written("The water is warm.")
            assertEquals(Versions(shown = 3, count = 3), session.playing.versions)

            session.undo()
            assertEquals("The water is cold.", session.playing.texts.last())
            assertEquals(Versions(shown = 2, count = 2), session.playing.versions)
        }

    @Test
    fun `an edit rewords the version showing and keeps the others`() = test { session, _ ->
        session.retry()
        beats.last.written("The water is cold.")
        session.editBeat(narration.id)
        session.typeNote("The water is ice.")
        session.submit()

        session.previousVersion()
        assertEquals(narration.text, session.playing.texts.last())
        session.nextVersion()
        assertEquals("The water is ice.", session.playing.texts.last())
    }

    // Typing

    @Test
    fun `typing is saved once it settles`() = test { session, repository ->
        session.typeTurn("I")
        session.typeTurn("I wait")
        assertTrue(repository.saved.isEmpty())
        advanceTimeBy(DefaultPlaySession.TYPING_SETTLES)
        runCurrent()
        assertEquals(listOf("I wait"), repository.saved.map { it.unsent.turn })
    }

    @Test
    fun `a turn longer than allowed is cut`() = test { session, _ ->
        session.typeTurn("a".repeat(Story.MAX_TURN_LENGTH + 10))
        assertEquals(Story.MAX_TURN_LENGTH, session.playing.turn.text.length)
    }

    @Test
    fun `typing waits while a model writes`() = test { session, _ ->
        session.advance()
        session.typeTurn("sneaked in")
        assertEquals("", session.playing.turn.text)
    }

    @Test
    fun `what is unsaved is saved when the screen goes`() = runTest(UnconfinedTestDispatcher()) {
        val repository = InMemoryStories(salt)
        val scope = CoroutineScope(coroutineContext + Job())
        val session = DefaultPlaySession(
            scope,
            repository,
            beats,
            CountingIds(),
            drafter,
            DefaultStoryCover(covers, artist),
            DefaultPlanTurn { 0 },
        )
        session.start(salt.id)
        session.typeTurn("I wait.")
        scope.cancel()
        runCurrent()
        assertEquals("I wait.", repository.stored().unsent.turn)
    }

    @Test
    fun `an open note survives the screen going`() = test { session, repository ->
        session.openReason()
        session.typeNote("Too neat.")
        advanceTimeBy(DefaultPlaySession.TYPING_SETTLES)
        runCurrent()
        assertEquals(Unsent(composer = Composer.Reason("Too neat.")), repository.stored().unsent)
    }

    // Leaving

    @Test
    fun `back leaves, saving what was typed`() = test { session, repository ->
        session.typeTurn("I wait.")
        session.outcomes.test {
            session.back()
            assertEquals(PlayOutcome.Left, awaitItem())
        }
        assertEquals("I wait.", repository.stored().unsent.turn)
    }

    @Test
    fun `back while a model writes asks first, and staying lets it finish`() = test { session, _ ->
        session.advance()
        session.back()
        assertTrue(session.playing.confirmingLeave)
        session.answerLeave(LeaveAnswer.Stay)
        assertFalse(session.playing.confirmingLeave)
        beats.last.written("The key is cold.")
        assertEquals("The key is cold.", session.playing.texts.last())
    }

    @Test
    fun `leaving while a model writes stops it and keeps the story as it was`() = test { session, repository ->
        session.typeTurn("I run.")
        session.advance()
        beats.last.writing("You run")
        session.back()
        session.outcomes.test {
            session.answerLeave(LeaveAnswer.Leave)
            assertEquals(PlayOutcome.Left, awaitItem())
        }
        assertTrue(beats.last.cancelled)
        assertEquals(salt.beats, repository.stored().beats)
        assertEquals("I run.", repository.stored().unsent.turn)
    }

    @Test
    fun `the question goes away when the writing ends on its own`() = test { session, _ ->
        session.advance()
        session.back()
        beats.last.written("Done.")
        assertFalse(session.playing.confirmingLeave)
        session.answerLeave(LeaveAnswer.Leave)
        assertEquals("Done.", session.playing.texts.last())
    }

    @Test
    fun `back before the story opens leaves at once`() = test(open = null) { session, _ ->
        session.outcomes.test {
            session.start(StoryId("gone"))
            session.back()
            assertEquals(PlayOutcome.Left, awaitItem())
        }
    }

    @Test
    fun `a new beat gets a fresh id`() = test(Story(StoryId("salt"), StorySetup(), listOf(opening))) { session, _ ->
        session.typeTurn("I go.")
        session.advance()
        beats.last.written("You go.")
        val ids = session.playing.beats.map(PlayBeat::id)
        assertEquals(ids.distinct(), ids)
        assertTrue(ids.drop(1).all { it != BeatId("b-open") })
    }
}
