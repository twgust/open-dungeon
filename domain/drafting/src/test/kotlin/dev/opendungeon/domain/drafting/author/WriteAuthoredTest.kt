package dev.opendungeon.domain.drafting.author

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.ReasoningEffort
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.QueuedStructuredGenerator
import dev.opendungeon.domain.drafting.ScriptedTextGenerator
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.drafting.drafter
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WriteAuthoredTest {

    private val ada = Character(
        id = CharacterId("ada"),
        name = "Ada Vance",
        secret = Secret.Sealed("She left the box on the driveway herself."),
    )

    private val story = Story(
        id = StoryId("story-7"),
        setup = StorySetup(essentials = "A quiet street of new houses.", cast = listOf(ada)),
        beats = listOf(
            Beat(BeatId("b1"), Beat.Kind.Opening, "The moving truck pulls away."),
            Beat(BeatId("b2"), Beat.Kind.Turn, "I carry the boxes inside."),
        ),
        style = StoryStyle(staging = Staging.Authored),
    )

    private val world =
        situation(
            people = listOf(person("Ada Vance")),
            planted = listOf(detail("A tooth mark on a flap", recent = true)),
        )

    private val telling = ScriptedTextGenerator(
        listOf(TextEvent.Delta("Next door, a light goes out."), TextEvent.Completed(usage = null, cutOff = false)),
    )

    @Test
    fun `a beat is read, imagined from each drawn seed, judged, chosen and only then narrated from the plan`() =
        runTest {
            val planners = QueuedStructuredGenerator(
                Outcome.Success(world),
                Outcome.Success(IdeasPayload(listOf(idea("Ada's porch light goes out"), idea("Ada calls a shelter")))),
                Outcome.Success(IdeasPayload(listOf(idea("The flap was chewed from inside"), idea("Nothing at all")))),
                Outcome.Success(
                    VerdictsPayload(
                        listOf(verdict(1, grounded = false), verdict(2), verdict(3, leavesYouFree = false)),
                    ),
                ),
            )
            // Seeds: Ada weighs 2, the recent tooth mark 1: roll 0 is Ada, then the mark. Only idea 2 passes: roll 0.
            val write = DefaultWriteAuthored(telling, planners, rolls(0, 0, 0))

            val progress = write(story, upTo = 2, ask = BeatAsk.Next(), model = drafter).toList()

            assertEquals(WritingProgress.Written("Next door, a light goes out."), progress.last())
            assertEquals(4, planners.requests.size)
            val imagined = planners.requests.subList(1, 3).map { it.messages.last().text }
            assertTrue("Ada Vance, who wants quiet" in imagined[0], "The first seed is Ada")
            assertTrue("A tooth mark on a flap" in imagined[1], "The second seed is the tooth mark")
            val told = telling.requests.single().messages.last().text
            assertTrue("What happens: Ada calls a shelter" in told, "The narrator is handed the chosen idea")
            assertFalse("Ada's porch light" in told, "Ideas not chosen never reach the narrator")
        }

    @Test
    fun `the planners read every card whole, secrets included, and the narrator the cards the plan names, without`() =
        runTest {
            val planners = QueuedStructuredGenerator(
                Outcome.Success(world),
                Outcome.Success(IdeasPayload(listOf(idea("Ada waters her roses")))),
                Outcome.Success(IdeasPayload(listOf(idea("Ada waters her roses again")))),
                Outcome.Success(VerdictsPayload(listOf(verdict(1), verdict(2)))),
            )

            DefaultWriteAuthored(telling, planners, rolls(0, 0, 0)).invoke(story, 2, BeatAsk.Next(), drafter).toList()

            assertTrue("She left the box on the driveway herself." in planners.requests.first().messages.last().text)
            val told = telling.requests.single().messages.joinToString { it.text }
            assertTrue("Ada Vance" in told, "The narrator gets the card of whoever the plan names")
            assertFalse("She left the box" in told, "A secret reaches the narrator only through the plan")
        }

    @Test
    fun `only the editor thinks, and lightly, where the model lets the others not`() = runTest {
        val thinker = DraftingModel(
            drafter.model.copy(
                reasoning = ReasoningSupport(
                    mandatory = false,
                    enabledByDefault = true,
                    supportedEfforts = listOf("high", "medium", "low").map(::ReasoningEffort),
                    defaultEffort = ReasoningEffort("medium"),
                    supportsBudget = false,
                ),
            ),
            drafter.tuning,
        )
        val planners = QueuedStructuredGenerator(
            Outcome.Success(situation(planted = listOf(detail("A wick")))),
            Outcome.Success(IdeasPayload(listOf(idea("The lamp dies")))),
            Outcome.Success(VerdictsPayload(listOf(verdict(1)))),
        )

        DefaultWriteAuthored(telling, planners, rolls(0, 0)).invoke(story, 2, BeatAsk.Next(), thinker).toList()

        val reasoning = planners.requests.map { it.tuning.reasoning }
        assertEquals(listOf(Reasoning.Off, Reasoning.Off, Reasoning.On(ReasoningEffort("low"))), reasoning)
        assertEquals(drafter.tuning, telling.requests.single().tuning, "The narrator writes as the player tuned it")
    }

    @Test
    fun `a beat written again is imagined knowing every version the player turned down`() = runTest {
        val shown = story.copy(
            beats = story.beats + Beat(BeatId("b3"), Beat.Kind.Narration, "A cat brings you a gift."),
        )
        val planners = QueuedStructuredGenerator(
            Outcome.Success(situation(planted = listOf(detail("A wick")))),
            Outcome.Success(IdeasPayload(listOf(idea("The lamp dies")))),
            Outcome.Success(VerdictsPayload(listOf(verdict(1)))),
        )

        DefaultWriteAuthored(telling, planners, rolls(0, 0)).invoke(shown, 2, BeatAsk.Again(), drafter).toList()

        assertTrue("A cat brings you a gift." in planners.requests[1].messages.last().text)
    }

    @Test
    fun `a situation read ahead serves the beat after the player's turn, and writing that beat again`() = runTest {
        val beforeTurn = story.copy(beats = story.beats.take(1))
        val planners = QueuedStructuredGenerator(
            Outcome.Success(world),
            Outcome.Success(IdeasPayload(listOf(idea("Ada waters her roses")))),
            Outcome.Success(IdeasPayload(listOf(idea("The flap was chewed from inside")))),
            Outcome.Success(VerdictsPayload(listOf(verdict(1), verdict(2)))),
            Outcome.Success(IdeasPayload(listOf(idea("Ada calls a shelter")))),
            Outcome.Success(IdeasPayload(listOf(idea("A van idles outside")))),
            Outcome.Success(VerdictsPayload(listOf(verdict(1), verdict(2)))),
        )
        val write = DefaultWriteAuthored(telling, planners, rolls(0, 0, 0, 0, 0, 0))

        write.prepare(beforeTurn, drafter)
        write(story, 2, BeatAsk.Next(), drafter).toList()
        val shown = story.copy(beats = story.beats + Beat(BeatId("b3"), Beat.Kind.Narration, "Ada waters her roses."))
        write(shown, 2, BeatAsk.Again(), drafter).toList()

        assertEquals(7, planners.requests.size, "The situation was read once, ahead of the turn")
        assertFalse("The player's attempt: Make coffee" in planners.requests[1].messages.last().text)
        assertTrue("carry the boxes inside" in planners.requests[1].messages.last().text, "The turn is in the story")
    }

    @Test
    fun `a story changed since it was read ahead is read again`() = runTest {
        val planners = QueuedStructuredGenerator(
            Outcome.Success(world),
            Outcome.Success(world),
            Outcome.Success(IdeasPayload(listOf(idea("Ada waters her roses")))),
            Outcome.Success(IdeasPayload(listOf(idea("The flap was chewed from inside")))),
            Outcome.Success(VerdictsPayload(listOf(verdict(1), verdict(2)))),
        )
        val write = DefaultWriteAuthored(telling, planners, rolls(0, 0, 0))
        write.prepare(story.copy(beats = story.beats.take(1)), drafter)

        val edited = story.copy(beats = listOf(story.beats[0].edited("The van pulls away.")) + story.beats[1])
        write(edited, 2, BeatAsk.Next(), drafter).toList()

        assertEquals(5, planners.requests.size, "Read ahead, then read again for the edited story")
    }

    @Test
    fun `a failed read fails the beat, and nothing is narrated`() = runTest {
        val planners = QueuedStructuredGenerator(Outcome.Failure(GenerationError.Refused))

        val progress = DefaultWriteAuthored(
            telling,
            planners,
            rolls(),
        ).invoke(story, 2, BeatAsk.Next(), drafter).toList()

        assertEquals(listOf(WritingProgress.Failed(DraftingError.Generation(GenerationError.Refused))), progress)
        assertTrue(telling.requests.isEmpty())
    }

    @Test
    fun `a seed whose request fails leaves the others' ideas to choose from`() = runTest {
        val planners = QueuedStructuredGenerator(
            Outcome.Success(world),
            Outcome.Failure(GenerationError.Interrupted),
            Outcome.Success(IdeasPayload(listOf(idea("The flap was chewed from inside")))),
            Outcome.Success(VerdictsPayload(listOf(verdict(1)))),
        )

        val progress = DefaultWriteAuthored(telling, planners, rolls(0, 0, 0))
            .invoke(story, 2, BeatAsk.Next(), drafter).toList()

        assertEquals(WritingProgress.Written("Next door, a light goes out."), progress.last())
        assertTrue("The flap was chewed from inside" in telling.requests.single().messages.last().text)
    }
}
