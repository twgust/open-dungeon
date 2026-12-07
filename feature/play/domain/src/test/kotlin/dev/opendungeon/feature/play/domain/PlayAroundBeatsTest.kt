package dev.opendungeon.feature.play.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.DefaultParameters
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.assistant.EditResult
import dev.opendungeon.domain.cover.Cover
import dev.opendungeon.domain.cover.CoverFailure
import dev.opendungeon.domain.cover.CoverWork
import dev.opendungeon.domain.cover.testing.FakeCoverArtist
import dev.opendungeon.domain.cover.testing.InMemoryCovers
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.drafting.ensemble.DefaultPlanTurn
import dev.opendungeon.domain.openrouter.testing.aiModel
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** A model that takes temperature and top-k, but not top-p. */
private val sampled = aiModel("acme/sampled", parameters = listOf("temperature", "top_k"))

/**
 * Play around the beats: the model that writes, what writing costs, revising the setup, and whom a line was said to.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayAroundBeatsTest {

    private val beats = ScriptedBeats()
    private val drafter = FakeDrafter()
    private val covers = InMemoryCovers()
    private val artist = FakeCoverArtist()
    private val tuner = KeptTunings()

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
                IdleChronicle,
                tuner,
            )
        if (open != null) session.start(open)
        block(session, repository)
    }

    private val PlaySession.playing: PlayState get() = assertIs<Play.Playing>(state.value).state

    @Test
    fun `the story's writer is followed once it opens, and named with whose choice it is`() = test { session, _ ->
        assertEquals(listOf(salt.id), drafter.following)
        assertEquals(false, session.playing.model?.own)
        assertEquals(storyteller.model.name, session.playing.model?.name)

        drafter.model.value = StoryModel(storyteller, own = true)
        assertEquals(true, session.playing.model?.own)
        drafter.model.value = null
        assertNull(session.playing.model)
    }

    @Test
    fun `the writer is named apart from its maker, with the samplers it takes in a fixed order`() = test { session, _ ->
        val deepSeek = aiModel(
            "deepseek/v3",
            name = "DeepSeek: DeepSeek V3",
            parameters = listOf("top_k", "max_tokens", "temperature"),
            defaults = DefaultParameters(temperature = 0.7),
        )
        drafter.model.value = StoryModel(DraftingModel(deepSeek, Tuning(topK = 200)), own = false)

        val line = assertNotNull(session.playing.model)
        assertEquals("DeepSeek V3", line.name)
        assertEquals("DeepSeek", line.maker)
        assertEquals(listOf(Sampler.Temperature, Sampler.TopK), line.samplers.map(SamplerLine::sampler))
        val (temperature, topK) = line.samplers
        assertNull(temperature.value)
        assertEquals(0.7, temperature.shown, "unset sits at the model's own default")
        assertEquals(200.0, topK.value)
        assertTrue(topK.whole)
        assertTrue(200.0 in topK.range, "a top-k of a few hundred is ordinary")
    }

    @Test
    fun `a name without a maker is shown whole`() = test { session, _ ->
        assertEquals(storyteller.model.name, session.playing.model?.name)
        assertNull(session.playing.model?.maker)
    }

    @Test
    fun `tuning keeps the writer's tuning rounded to what the sampler takes`() = test { session, _ ->
        drafter.model.value = StoryModel(DraftingModel(sampled, Tuning(topP = 0.9)), own = true)

        session.tune(Sampler.Temperature, 1.234)
        session.tune(Sampler.TopK, 199.6)

        assertEquals(
            listOf(sampled.id to Tuning(temperature = 1.23, topP = 0.9), sampled.id to Tuning(topP = 0.9, topK = 200)),
            tuner.kept,
        )
    }

    @Test
    fun `a sampler let go beside where it sits unset is unset again`() = test { session, _ ->
        drafter.model.value = StoryModel(DraftingModel(sampled, Tuning(temperature = 1.5, topK = 40)), own = false)

        session.tune(Sampler.Temperature, 1.02)
        session.tune(Sampler.TopK, 0.0)

        assertEquals(listOf(Tuning(topK = 40), Tuning(temperature = 1.5)), tuner.kept.map { it.second })
    }

    @Test
    fun `a sampler the writer does not take, or a value already kept, changes nothing`() = test { session, _ ->
        drafter.model.value = StoryModel(DraftingModel(sampled, Tuning(temperature = 0.8)), own = false)

        session.tune(Sampler.TopP, 0.5)
        session.tune(Sampler.Temperature, 0.8)

        assertEquals(emptyList(), tuner.kept)
    }

    @Test
    fun `nothing is tuned while a model writes`() = test { session, _ ->
        drafter.model.value = StoryModel(DraftingModel(sampled, Tuning.Untouched), own = false)
        session.advance()

        session.tune(Sampler.Temperature, 0.4)

        assertEquals(emptyList(), tuner.kept)
    }

    @Test
    fun `a tuning that cannot be kept says so`() = test { session, _ ->
        drafter.model.value = StoryModel(DraftingModel(sampled, Tuning.Untouched), own = false)
        tuner.failure = DataError.Storage(StorageError.Full)

        session.outcomes.test {
            session.tune(Sampler.Temperature, 0.4)
            assertEquals(PlayOutcome.Failed(PlayFailure.Storage(StorageError.Full)), awaitItem())
        }
    }

    @Test
    fun `limits are set on their own, the rest of the setup as it is`() = test { session, repository ->
        val limits = ContentLimits(desire = ContentLimits.Desire.AllTheWay, violence = ContentLimits.Violence.Offstage)
        val before = repository.stored().setup

        session.setLimits(limits)

        val stored = repository.stored().setup
        assertEquals(limits, stored.limits)
        assertEquals(before.copy(limits = limits), stored)
        assertEquals(limits, session.playing.setup.limits)
    }

    @Test
    fun `limits are not set while a model writes`() = test { session, repository ->
        session.advance()
        session.setLimits(ContentLimits(desire = ContentLimits.Desire.AllTheWay))
        assertEquals(ContentLimits(), repository.stored().setup.limits)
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
    fun `what the narrator was sent shows from the first beat asked for, and follows each one after`() = test {
        session,
        _,
        ->
        assertNull(session.playing.sent)

        session.advance()
        assertEquals("${salt.beats.last().text} (${BeatAsk.Next()})", session.playing.sent?.text)
        beats.last.written("The tide turns.")

        session.retry()
        assertEquals("The tide turns. (${BeatAsk.Again()})", session.playing.sent?.text)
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
