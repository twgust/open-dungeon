package dev.opendungeon.feature.play.domain

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.assistant.EditResult
import dev.opendungeon.domain.context.Recap
import dev.opendungeon.domain.context.Scene
import dev.opendungeon.domain.context.ScenePerson
import dev.opendungeon.domain.cover.Cover
import dev.opendungeon.domain.cover.CoverFailure
import dev.opendungeon.domain.cover.CoverWork
import dev.opendungeon.domain.cover.testing.FakeCoverArtist
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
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
import kotlin.time.Instant

/**
 * Play around the beats: the model that writes, what writing costs, how a beat was told, revising the setup, the recap
 * on return, and the scene the next turn is played in.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayAroundBeatsTest {

    private val beats = ScriptedBeats()
    private val drafter = FakeDrafter()
    private val recaps = FakeRecap()
    private val scenes = FakeScenes()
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
                drafter,
                KeptLedgers(),
                recaps,
                scenes,
                DefaultStoryCover(covers, artist),
            )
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
        assertEquals(emptyList(), artist.asked)
    }

    @Test
    fun `opening a story asks for its cover, which shows as it is painted and kept`() = test { session, _ ->
        assertEquals(listOf("ensure(${salt.id.value})"), artist.asked)
        assertEquals(CoverLine(), session.playing.cover)

        artist.work.value = mapOf(salt.id to CoverWork.Painting)
        assertEquals(CoverLine(painting = true), session.playing.cover)
        val kept =
            assertIs<Outcome.Success<Cover>>(
                covers.keep(salt.id, "harbour".encodeToByteArray(), Instant.fromEpochSeconds(500)),
            )
        artist.work.value = emptyMap()
        assertEquals(CoverLine(image = kept.value), session.playing.cover)

        artist.work.value = mapOf(salt.id to CoverWork.Failed(CoverFailure.Paint(salt.id, DataError.Network)))
        assertEquals(CoverLine(image = kept.value, failed = true), session.playing.cover)
    }

    @Test
    fun `painting the cover anew is the artist's to do`() = test { session, _ ->
        session.repaintCover()
        assertEquals(listOf("ensure(${salt.id.value})", "repaint(${salt.id.value})"), artist.asked)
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
            SetupRevision("Write in a hush.", " The key is a lie. ", ContentLimits(note = " no gore "))
        session.reviseSetup(revision)

        val stored = repository.stored()
        assertEquals("The key is a lie.", stored.setup.essentials)
        assertEquals("no gore", stored.setup.limits.note)
        assertEquals(salt.beats.last().id, stored.revisedAfter)
        assertEquals(
            revision.copy(essentials = "The key is a lie.", limits = ContentLimits(note = "no gore")),
            session.playing.setup,
        )

        val saves = repository.saved.size
        session.reviseSetup(session.playing.setup)
        assertEquals(saves, repository.saved.size, "a revision that changes nothing is not one")
    }

    @Test
    fun `the setup is not revised while a model writes`() = test { session, repository ->
        session.advance()
        session.reviseSetup(SetupRevision("", "Another story.", ContentLimits()))
        assertEquals("", repository.stored().setup.essentials)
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
            scenes,
            DefaultStoryCover(covers, artist),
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
                scenes,
                DefaultStoryCover(covers, artist),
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
        val after = before.copy(instructions = "Bright and quick")

        assertEquals(EditResult.Made, session.reviseSetup(before, after))
        assertEquals("Bright and quick", repository.stored().setup.instructions)
        assertEquals(narration.id, repository.stored().revisedAfter)

        assertEquals(EditResult.Outdated, session.reviseSetup(before, before.copy(instructions = "Grim")))
        assertEquals("Bright and quick", repository.stored().setup.instructions)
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

    // The scene

    private val ilse = ScenePerson(CharacterId("ilse"), "Ilse")
    private val kael = ScenePerson(CharacterId("kael"), "Kael")

    /** Oren was never cast: the story met him in play. */
    private val oren = ScenePerson(CharacterId("oren"), "Oren")

    private val square = Scene(time = "Sunday noon", cast = listOf(ilse, kael, oren), present = listOf(ilse, oren))

    @Test
    fun `the scene says when it is and who is there, once the story told any of it`() = test { session, _ ->
        assertEquals(listOf(salt.id), scenes.following)
        assertNull(session.playing.scene)

        scenes.scene.value = square
        assertEquals(SceneLine("Sunday noon", listOf("Ilse", "Oren")), session.playing.scene)

        scenes.scene.value = square.copy(present = emptyList())
        assertEquals(SceneLine("Sunday noon", emptyList()), session.playing.scene)

        scenes.scene.value = square.copy(time = null)
        assertEquals(SceneLine(null, listOf("Ilse", "Oren")), session.playing.scene)
    }

    @Test
    fun `a line said is the scene's to hear, so it is sent with no listeners of its own`() = test { session, _ ->
        scenes.scene.value = square
        session.chooseMode(TurnMode.Say)
        session.typeTurn("Not here.")
        session.advance()

        val said = beats.last.story.beats.last()
        assertEquals(TurnMode.Say, said.mode)
        assertNull(said.telling)
        assertEquals(emptyList(), session.playing.beats.last().to)
    }

    @Test
    fun `a line whispered before scenes decided who hears still names whom, met in play or cast`() {
        val whispered = Beat(
            BeatId("b-whisper"),
            Beat.Kind.Turn,
            "Not here.",
            TurnMode.Say,
            tellings = listOf(Telling(listOf(Told("Not here.", Hearers.Only(setOf(ilse.id, oren.id)))))),
        )
        val story = salt.copy(
            setup = salt.setup.copy(cast = listOf(Character(ilse.id, name = "Ilse"))),
            beats = salt.beats + whispered,
        )
        test(story) { session, _ ->
            // Until the scene is read, the setup names whom it can, and the rest are someone.
            assertEquals(listOf("Ilse", "someone"), session.playing.beats.last().to)

            scenes.scene.value = square
            assertEquals(listOf("Ilse", "Oren"), session.playing.beats.last().to)
        }
    }

    @Test
    fun `continue leaves the beat to the people, and narrating opens it as asked, again too`() = test { session, _ ->
        session.advance()
        assertEquals(BeatLead.People, beats.last.ask.lead)
        beats.last.written("\"Out.\"")

        session.narrate(BeatLead.DescribeScene)
        assertEquals(BeatAsk.Next(guide = null, lead = BeatLead.DescribeScene), beats.last.ask)
        beats.last.written("The lamp gutters.")

        session.retry()
        assertEquals(BeatAsk.Again(guide = null, reason = null, lead = BeatLead.DescribeScene), beats.last.ask)
    }
}
