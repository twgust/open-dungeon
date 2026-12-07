package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.cover.testing.FakeCoverArtist
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.ensemble.PlanTurn
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class EnsemblePlayTest {

    private val maren = Character(CharacterId("maren"), name = "Maren")
    private val ilse = Character(CharacterId("ilse"), name = "Ilse")
    private val both = setOf(maren.id, ilse.id)
    private val told = salt.copy(
        setup = StorySetup(cast = listOf(maren, ilse)),
        beats = listOf(opening.copy(text = "Maren and Ilse wait on the salt flats.")),
        style = StoryStyle(staging = Staging.Ensemble),
    )

    private val marenSays = Cue(Actor.Person(maren.id), Act.Say, both)
    private val ilseDoes = Cue(Actor.Person(ilse.id), Act.Do, both)
    private val outcome = Cue(Actor.Narrator, Act.Outcome, both)

    /** Plans every turn as [moves], and keeps what it was asked to plan from. */
    private class Plans(var moves: List<Cue>) : PlanTurn {
        val asked = mutableListOf<Story>()

        override fun invoke(story: Story, lead: BeatLead): List<Cue> = moves.also { asked += story }
    }

    private val beats = ScriptedBeats()
    private val plans = Plans(listOf(marenSays, ilseDoes, outcome))

    private fun test(block: suspend TestScope.(PlaySession, InMemoryStories) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val repository = InMemoryStories(told)
            val session = DefaultPlaySession(
                backgroundScope,
                repository,
                beats,
                CountingIds("new"),
                FakeDrafter(),
                DefaultStoryCover(InMemoryCovers(), FakeCoverArtist()),
                plans,
                IdleChronicle,
                KeptTunings(),
                moveGap = Duration.ZERO,
            )
            session.start(told.id)
            block(session, repository)
        }

    private val PlaySession.playing: PlayState get() = assertIs<Play.Playing>(state.value).state

    private val InMemoryStories.beats: List<Beat> get() = stored().beats

    @Test
    fun `an action sent is a move of its own, and the field turns to a line that may follow`() = test {
        session,
        stored,
        ->
        session.typeTurn("I raise the lantern.")
        session.advance()

        assertTrue(beats.runs.isEmpty(), "Nobody moves before the player's turn is over")
        val sent = stored.beats.last()
        assertEquals(Cue(Actor.Player, Act.Do, both), sent.cue)
        assertEquals(TurnMode.Say, session.playing.turn.mode)
        assertTrue(session.playing.turn.lineMayFollow)

        session.typeTurn("Who's there?")
        session.advance()
        assertEquals(1, beats.runs.size)
        assertEquals(Act.Say, beats.last.story.beats.last().cue?.act, "The line is the turn's, before the cast moves")
    }

    @Test
    fun `a turn's moves are written one after another, each kept as its own beat with its cue`() = test {
        session,
        stored,
        ->
        session.advance()
        assertEquals(marenSays, (beats.last.ask as BeatAsk.Next).cue)
        beats.last.written("\"The tide.\"")
        assertEquals(marenSays, stored.beats.last().cue)

        assertEquals(ilseDoes, (beats.last.ask as BeatAsk.Next).cue)
        assertEquals("\"The tide.\"", beats.last.story.beats.last().text, "The next move sees the one before")
        beats.last.written("Ilse runs for the dunes.")
        beats.last.written("She makes it, barely.")

        assertEquals(3, beats.runs.size)
        assertEquals(listOf(marenSays, ilseDoes, outcome), stored.beats.drop(1).map { it.cue })
        assertNull(session.playing.writing)
        assertEquals(listOf("Maren", "Ilse", null), session.playing.beats.drop(1).map { it.mover })
        assertEquals(listOf(false, true, false), session.playing.beats.drop(1).map { it.action })
    }

    @Test
    fun `undo takes a turn back one move at a time`() = test { session, stored ->
        session.advance()
        beats.last.written("\"The tide.\"")
        beats.last.written("Ilse runs for the dunes.")
        beats.last.written("She makes it, barely.")

        session.undo()
        assertEquals(3, stored.beats.size)
        session.undo()
        assertEquals(2, stored.beats.size)
    }

    @Test
    fun `stopping keeps what the move wrote and drops the rest of the turn`() = test { session, stored ->
        session.advance()
        beats.last.written("\"The tide.\"")
        beats.last.writing("Ilse runs")
        session.stop()

        assertEquals(listOf("\"The tide.\"", "Ilse runs"), stored.beats.drop(1).map { it.text })
        assertEquals(2, beats.runs.size)
        assertNull(session.playing.writing)
    }

    @Test
    fun `a move that fails keeps the moves before it, and trying again goes on from it`() = test { session, stored ->
        session.advance()
        beats.last.written("\"The tide.\"")
        beats.last.failed(DraftingError.Generation(GenerationError.Interrupted))
        assertEquals(2, stored.beats.size)
        assertIs<Status.Failed>(session.playing.status)

        session.tryAgain()
        assertEquals(ilseDoes, (beats.last.ask as BeatAsk.Next).cue)
        beats.last.written("Ilse runs for the dunes.")
        assertEquals(outcome, (beats.last.ask as BeatAsk.Next).cue)
        assertEquals(1, plans.asked.size, "The turn goes on as planned, not planned again")
    }

    @Test
    fun `retrying writes the last move again as the same move`() = test { session, stored ->
        session.advance()
        beats.last.written("\"The tide.\"")
        beats.last.written("Ilse runs for the dunes.")
        beats.last.written("She makes it, barely.")

        session.retry()
        assertIs<BeatAsk.Again>(beats.last.ask)
        beats.last.written("She falls short.")
        assertEquals(outcome, stored.beats.last().cue)
        assertEquals(2, stored.beats.last().versions)
    }

    @Test
    fun `moving someone out of the scene is used by the next turn, then carried by its beats`() = test {
        session,
        stored,
        ->
        assertEquals(listOf(true, true), session.playing.scene?.map { it.here })
        session.moveInOrOut(ilse.id)
        assertEquals(listOf(true, false), session.playing.scene?.map { it.here })

        session.typeTurn("Hello?")
        session.chooseMode(TurnMode.Say)
        session.advance()
        assertEquals(setOf(maren.id), beats.last.story.beats.last().cue?.scene)
        assertEquals(setOf(maren.id), plans.asked.single().unsent.scene)
        assertNull(beats.last.story.unsent.scene, "Once the turn's beats record the scene, it is set no longer")
        beats.last.written("\"The tide.\"")
        assertNull(stored.stored().unsent.scene)
    }

    @Test
    fun `told by its narrator, the story plans no moves and records no cues`() = test { session, stored ->
        session.setStyle(StoryStyle(staging = Staging.Narrator))
        session.typeTurn("I raise the lantern.")
        session.advance()
        beats.last.written("The light catches the water.")

        assertTrue(plans.asked.isEmpty())
        assertTrue(stored.beats.all { it.cue == null })
        assertNull(session.playing.scene)
        assertFalse(session.playing.turn.lineMayFollow)
    }
}
