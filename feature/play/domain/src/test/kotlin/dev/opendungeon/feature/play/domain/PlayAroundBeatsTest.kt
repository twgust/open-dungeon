package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.assistant.EditResult
import dev.opendungeon.domain.context.Recap
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days

/** Play around the beats: the model that writes, what writing costs, how a beat was told, revising the setup, and the recap on return. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayAroundBeatsTest {

    private val beats = ScriptedBeats()
    private val drafter = FakeDrafter()
    private val recaps = FakeRecap()

    private fun test(
        story: Story = salt,
        open: StoryId? = salt.id,
        block: suspend TestScope.(PlaySession, InMemoryStories) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val repository = InMemoryStories(story)
        val session =
            DefaultPlaySession(backgroundScope, repository, beats, CountingIds("new"), drafter, KeptLedgers(), recaps)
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

    @Test
    fun `a revised setup is saved, marked after the last beat, and shown to revise again`() = test {
        session,
        repository,
        ->
        val revision =
            SetupRevision("The key is a lie.", "told in a hush", "a salt town", ContentLimits(note = " no gore "))
        session.reviseSetup(revision)

        val stored = repository.stored()
        assertEquals(Phrase.Own("The key is a lie."), stored.setup.premise)
        assertEquals("no gore", stored.setup.limits.note)
        assertEquals(salt.beats.last().id, stored.revisedAfter)
        assertEquals(revision.copy(limits = ContentLimits(note = "no gore")), session.playing.setup)

        val saves = repository.saved.size
        session.reviseSetup(session.playing.setup)
        assertEquals(saves, repository.saved.size, "a revision that changes nothing is not one")
    }

    @Test
    fun `the setup is not revised while a model writes`() = test { session, repository ->
        session.advance()
        session.reviseSetup(SetupRevision("Another story.", "", "", ContentLimits()))
        assertNull(repository.stored().setup.premise)
    }

    @Test
    fun `a recap shows on return until it is put away`() = runTest(UnconfinedTestDispatcher()) {
        val recap =
            Recap(
                awayFor = 2.days,
                time = "Sunday, dawn",
                present = listOf("Maren"),
                lately = listOf("The key is cold."),
            )
        recaps.recap = recap
        val session = DefaultPlaySession(
            backgroundScope,
            InMemoryStories(salt),
            beats,
            CountingIds("new"),
            drafter,
            KeptLedgers(),
            recaps,
        )
        session.start(salt.id)

        assertEquals(listOf(salt.id), recaps.asked)
        assertEquals(recap, session.playing.recap)
        session.dismissRecap()
        assertNull(session.playing.recap)
    }

    @Test
    fun `a recap hides while a model writes and is gone once the story moves on`() =
        runTest(UnconfinedTestDispatcher()) {
            recaps.recap =
                Recap(awayFor = 2.days, time = null, present = emptyList(), lately = listOf("The key is cold."))
            val session = DefaultPlaySession(
                backgroundScope,
                InMemoryStories(salt),
                beats,
                CountingIds("new"),
                drafter,
                KeptLedgers(),
                recaps,
            )
            session.start(salt.id)

            session.advance()
            assertNull(session.playing.recap)
            beats.last.written("The tide turns.")
            assertNull(session.playing.recap)
        }

    @Test
    fun `cards edited while playing reach the next beat, and play never writes them back`() = test {
        session,
        repository,
        ->
        val maren = Character(CharacterId("maren"), name = "Maren")
        val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill")
        // As the people screen does, beside play: the cards change in storage, not in the session.
        val carded = repository.stored().let {
            it.copy(setup = it.setup.copy(cast = listOf(maren), lore = listOf(mill)))
        }
        repository.byId.value += salt.id to carded

        session.advance()
        assertEquals(listOf(maren), beats.last.story.setup.cast)
        assertEquals(listOf(mill), beats.last.story.setup.lore)

        repository.byId.value += salt.id to carded.copy(setup = carded.setup.copy(lore = emptyList()))
        beats.last.written("The mill is gone.")
        assertEquals(emptyList(), repository.stored().setup.lore, "the session's save keeps the cards as stored")
    }

    @Test
    fun `the assistant revises the setup through play, unless it changed since it was proposed`() = test {
        session,
        repository,
        ->
        val before = SetupRevision.of(salt.setup)
        val after = before.copy(tone = "Bright and quick")

        assertEquals(EditResult.Made, session.reviseSetup(before, after))
        assertEquals(Phrase.Own("Bright and quick"), repository.stored().setup.tone)
        assertEquals(narration.id, repository.stored().revisedAfter)

        assertEquals(EditResult.Outdated, session.reviseSetup(before, before.copy(tone = "Grim")))
        assertEquals(Phrase.Own("Bright and quick"), repository.stored().setup.tone)
    }

    @Test
    fun `the assistant rewrites a beat as an edit that can be taken back, and waits while a beat is written`() = test {
        session,
        repository,
        ->
        assertEquals(EditResult.Outdated, session.rewriteBeat(turn.id, "Something else.", "I wait."))
        assertEquals(EditResult.Made, session.rewriteBeat(turn.id, turn.text, "You snatch the key."))
        assertEquals("You snatch the key.", repository.stored().beats[1].text)

        session.undo()
        assertEquals(turn.text, repository.stored().beats[1].text)

        session.advance()
        assertEquals(EditResult.Busy, session.rewriteBeat(turn.id, turn.text, "You wait."))
        beats.last.written("The tide turns.")
        assertEquals(EditResult.Made, session.rewriteBeat(turn.id, turn.text, "You wait."))
    }

    @Test
    fun `a beat keeps how it was told, part by part, written to the end or stopped partway`() = test {
        session,
        repository,
        ->
        val told = Telling(
            listOf(
                Told("Ilse looks up."),
                Told("\"Late again,\" she says.", speaker = Speaker.Person(CharacterId("ilse"))),
            ),
        )
        session.advance()
        beats.last.written(told.text, telling = told)
        assertEquals(told, repository.stored().beats.last().telling)

        val partway = Telling(listOf(Told("Ilse sighs.")))
        session.advance()
        beats.last.writing(partway.text, partway)
        session.stop()
        assertEquals(partway, repository.stored().beats.last().telling)
    }

    @Test
    fun `a line said to someone alone is heard only by them, and the next turn is said aloud again`() {
        val ilse = Character(CharacterId("ilse"), name = "Ilse")
        val story = salt.copy(setup = salt.setup.copy(cast = listOf(ilse)))
        test(story) { session, repository ->
            session.chooseMode(TurnMode.Say)
            assertEquals(listOf(Listener(ilse.id, "Ilse", picked = false)), session.playing.turn.listeners)

            session.sayTo(setOf(ilse.id, CharacterId("nobody")))
            assertEquals(listOf(Listener(ilse.id, "Ilse", picked = true)), session.playing.turn.listeners)
            session.typeTurn("Not here.")
            session.advance()

            val said = beats.last.story.beats.last()
            assertEquals(Hearers.Only(setOf(ilse.id)), said.telling?.parts?.single()?.heardBy)
            assertEquals(listOf("Ilse"), session.playing.beats.last().to)
            beats.last.written("She nods.")
            assertTrue(session.playing.turn.listeners.none { it.picked })
            assertEquals(emptySet(), repository.stored().unsent.to)
        }
    }
}
