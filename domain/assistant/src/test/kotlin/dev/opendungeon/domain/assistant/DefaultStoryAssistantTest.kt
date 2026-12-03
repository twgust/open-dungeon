package dev.opendungeon.domain.assistant

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.ToolCall
import dev.opendungeon.domain.generation.ToolGenerator
import dev.opendungeon.domain.generation.ToolMessage
import dev.opendungeon.domain.generation.ToolReply
import dev.opendungeon.domain.generation.ToolRequest
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultStoryAssistantTest {

    private val keeper = Character(CharacterId("c1"), role = "the lighthouse keeper", name = "Ines", wants = "quiet")
    private val mill = LoreCard(LoreId("m1"), LoreKind.Place, "The mill", "Burned down last winter.")
    private val story = Story(
        id = StoryId("salt"),
        setup = StorySetup(
            instructions = "Write with quiet dread.",
            essentials = "A storm cuts the island off.",
            cast = listOf(keeper),
            lore = listOf(mill),
        ),
        beats = listOf(
            Beat(BeatId("o"), Beat.Kind.Opening, "Rain hammers the glass."),
            Beat(BeatId("t1"), Beat.Kind.Turn, "I climb the stairs."),
            Beat(BeatId("n1"), Beat.Kind.Narration, "The lamp is out."),
        ),
    )
    private val tooled = aiModel("acme/tooled", name = "Tooled", parameters = listOf("tools", "temperature"))
    private val plain = aiModel("acme/plain", name = "Plain")

    private val stories = InMemoryStories(story)
    private val generator = ScriptedTools()
    private val edits = RecordingEdits()

    private fun TestScope.assistant(
        writer: DraftingModel? = DraftingModel(tooled, Tuning.Untouched),
        reader: DraftingModel? = writer,
    ): StoryAssistant {
        val ledgers = DefaultStoryLedgers(stories, InMemoryLedgers())
        val models = FixedModels(writer, reader)
        val factory = DefaultStoryAssistantFactory(ledgers, stories, models, generator, Counting())
        return factory.create(backgroundScope, edits).also {
            it.open(story.id)
            runCurrent()
        }
    }

    @Test
    fun `one request proposes a new person, shown as a diff, and approving it puts her in the cast`() = runTest {
        generator.replies += reply(
            call(
                AssistantTools.ADD_PERSON,
                """{"name":"Aiko Mori","role":"a cool-headed courier","traits":"calm, dry"}""",
            ),
            cost = "0.002",
        )
        generator.replies += reply(text = "I proposed Aiko Mori, a calm courier.", cost = "0.001")
        val assistant = assistant()

        assistant.ask("make a new character card, she should be cool, with a Japanese name")
        runCurrent()

        val state = assistant.state.value
        val proposal = state.proposals.single()
        assertEquals(
            listOf(
                DiffLine(DiffField.Name, null, "Aiko Mori"),
                DiffLine(DiffField.Role, null, "a cool-headed courier"),
                DiffLine(DiffField.Traits, null, "calm, dry"),
            ),
            proposal.diff,
        )
        assertEquals(
            listOf(
                AssistantLine.Player("make a new character card, she should be cool, with a Japanese name"),
                AssistantLine.Proposed(proposal.id),
                AssistantLine.Assistant("I proposed Aiko Mori, a calm courier."),
            ),
            state.lines,
        )
        assertEquals(BigDecimal("0.003"), state.spent)
        assertEquals("Tooled", state.model)
        assertEquals(listOf(keeper), stories.stored(story.id)!!.setup.cast, "Nothing is written before approval")

        assistant.approve(proposal.id)
        runCurrent()

        assertEquals(ProposalState.Applied, assistant.state.value.proposals.single().state)
        assertEquals("Aiko Mori", stories.stored(story.id)!!.setup.cast.last().name)
    }

    @Test
    fun `the model is shown the story by handle and told what each call proposed`() = runTest {
        generator.replies += reply(
            call(AssistantTools.EDIT_PERSON, """{"person":"p7","flaw":"proud"}""", id = "a"),
            call(AssistantTools.EDIT_PERSON, """{"person":"p1","flaw":"proud"}""", id = "b"),
        )
        generator.replies += reply(text = "Done.")
        val assistant = assistant()

        assistant.ask("Ines should be proud")
        runCurrent()

        val first = generator.requests.first()
        val system = (first.conversation.first() as ToolMessage.Chat).message.text
        assertTrue("p1: name: Ines; role: the lighthouse keeper; wants: quiet" in system, system)
        assertTrue("l1: place, The mill — Burned down last winter." in system, system)
        assertTrue("[b3, the narrator]\nThe lamp is out." in system, system)
        val results = generator.requests[1].conversation.filterIsInstance<ToolMessage.Result>()
        assertEquals(
            listOf(
                "Not proposed: there is no person p7; the people are p1.",
                "Proposed as change 1; the player will review it.",
            ),
            results.map { it.content },
        )
        assertEquals(listOf(DiffLine(DiffField.Flaw, null, "proud")), assistant.state.value.proposals.single().diff)
    }

    @Test
    fun `a card changed since it was proposed is not overwritten`() = runTest {
        generator.replies += reply(call(AssistantTools.EDIT_PERSON, """{"person":"p1","wants":"to leave"}"""))
        generator.replies += reply(text = "Done.")
        val assistant = assistant()
        assistant.ask("Ines wants to leave")
        runCurrent()

        stories.updateCard(story.id, keeper.copy(wants = "the sea"))
        assistant.approve(ProposalId(1))
        runCurrent()

        assertEquals(ProposalState.Outdated, assistant.state.value.proposals.single().state)
        assertEquals("the sea", stories.stored(story.id)!!.setup.cast.single().wants)
    }

    @Test
    fun `lore cards are added, edited and removed`() = runTest {
        generator.replies += reply(
            call(AssistantTools.ADD_LORE, """{"kind":"Thing","name":"The brass key"}""", id = "a"),
            call(AssistantTools.EDIT_LORE, """{"card":"l1","description":"Rebuilt in spring."}""", id = "b"),
            call(AssistantTools.REMOVE_LORE, """{"card":"l1"}""", id = "c"),
        )
        generator.replies += reply(text = "Done.")
        val assistant = assistant()
        assistant.ask("tidy the lore")
        runCurrent()

        assistant.approve(ProposalId(1))
        assistant.approve(ProposalId(2))
        runCurrent()
        assertEquals(
            listOf(
                mill.copy(description = "Rebuilt in spring."),
                LoreCard(LoreId("id1"), LoreKind.Thing, "The brass key"),
            ),
            stories.stored(story.id)!!.setup.lore,
        )

        assistant.approve(ProposalId(3))
        runCurrent()
        assertEquals(
            listOf(ProposalState.Applied, ProposalState.Applied, ProposalState.Outdated),
            assistant.state.value.proposals.map { it.state },
            "The card to remove was edited first, so it is not the card that was proposed for removal",
        )
    }

    @Test
    fun `the setup and beats are changed by play, and wait while play is busy`() = runTest {
        generator.replies += reply(
            call(
                AssistantTools.REVISE_SETUP,
                """{"instructions":"Write it bright.","own_limits":"No gore"}""",
                id = "a",
            ),
            call(AssistantTools.REWRITE_BEAT, """{"beat":"b2","text":"I race up the stairs."}""", id = "b"),
        )
        generator.replies += reply(text = "Done.")
        val assistant = assistant()
        assistant.ask("brighter, and I run")
        runCurrent()

        edits.answer = EditResult.Busy
        assistant.approve(ProposalId(1))
        runCurrent()
        assertEquals(AssistantNotice.WaitForBeat, assistant.state.value.notice)
        assertEquals(ProposalState.Pending, assistant.state.value.proposals.first().state)

        edits.answer = EditResult.Made
        assistant.approve(ProposalId(1))
        assistant.approve(ProposalId(2))
        runCurrent()

        val before = SetupRevision.of(story.setup)
        assertEquals(
            listOf<Any>(
                before to before.copy(instructions = "Write it bright.", limits = before.limits.copy(note = "No gore")),
                Triple(BeatId("t1"), "I climb the stairs.", "I race up the stairs."),
            ),
            edits.made,
        )
        assertEquals(
            listOf(ProposalState.Applied, ProposalState.Applied),
            assistant.state.value.proposals.map {
                it.state
            },
        )
    }

    @Test
    fun `the reader assists when the story's model cannot call tools, and neither is said so`() = runTest {
        generator.replies += reply(text = "Hello.")
        val withReader =
            assistant(writer = DraftingModel(plain, Tuning.Untouched), reader = DraftingModel(tooled, Tuning.Untouched))
        withReader.ask("hi")
        runCurrent()
        assertEquals(tooled, generator.requests.single().model)

        val neither = assistant(writer = DraftingModel(plain, Tuning.Untouched))
        neither.ask("hi")
        runCurrent()
        assertEquals(AssistantNotice.NoTools("Plain"), neither.state.value.notice)
        assertNull(neither.state.value.model)
        assertTrue(neither.state.value.lines.isEmpty())

        val none = assistant(writer = null)
        none.ask("hi")
        runCurrent()
        assertEquals(AssistantNotice.NoModel, none.state.value.notice)
    }

    @Test
    fun `a model that goes on calling tools is stopped, and a failure is told`() = runTest {
        repeat(DefaultStoryAssistant.MAX_ROUNDS) {
            generator.replies += reply(call(AssistantTools.REMOVE_LORE, """{"card":"l9"}""", id = "c$it"))
        }
        val assistant = assistant()
        assistant.ask("loop")
        runCurrent()
        assertEquals(AssistantNotice.TooLong, assistant.state.value.notice)
        assertEquals(false, assistant.state.value.working)

        generator.failure = GenerationError.Refused
        assistant.ask("again")
        runCurrent()
        assertEquals(AssistantNotice.Failed(GenerationError.Refused), assistant.state.value.notice)
    }

    @Test
    fun `what was said carries over to the next request, and a rejected proposal is told as rejected`() = runTest {
        generator.replies += reply(call(AssistantTools.ADD_LORE, """{"kind":"place","name":"The cove"}"""))
        generator.replies += reply(text = "I proposed the cove.")
        generator.replies += reply(text = "Understood.")
        val assistant = assistant()
        assistant.ask("add the cove")
        runCurrent()
        assistant.reject(ProposalId(1))

        assistant.ask("never mind")
        runCurrent()

        val last = generator.requests.last().conversation
        val system = (last.first() as ToolMessage.Chat).message.text
        assertTrue("change 1: add the card The cove, rejected by the player" in system, system)
        assertEquals(
            listOf(
                ChatMessage.User("add the cove"),
                ChatMessage.Assistant("I proposed the cove."),
                ChatMessage.User("never mind"),
            ),
            last.drop(1).map { (it as ToolMessage.Chat).message },
        )
        assertEquals(ProposalState.Rejected, assistant.state.value.proposals.single().state)
    }

    private fun call(tool: String, arguments: String, id: String = "call") = ToolCall(id, tool, arguments)

    private fun reply(vararg calls: ToolCall, text: String = "", cost: String? = null) =
        ToolReply(text, calls.toList(), cost?.let { Usage(1, 1, cost = BigDecimal(it)) }, cutOff = false)

    /** Answers each request with the next reply, or [failure] once set. */
    private class ScriptedTools : ToolGenerator {
        val replies = ArrayDeque<ToolReply>()
        val requests = mutableListOf<ToolRequest>()
        var failure: GenerationError? = null

        override suspend fun next(request: ToolRequest): Outcome<ToolReply, GenerationError> {
            requests += request
            failure?.let { return Outcome.Failure(it) }
            return Outcome.Success(replies.removeFirst())
        }
    }

    private class RecordingEdits : StoryEdits {
        var answer = EditResult.Made
        val made = mutableListOf<Any>()

        override suspend fun reviseSetup(before: SetupRevision, after: SetupRevision): EditResult =
            answer.also { if (it == EditResult.Made) made += before to after }

        override suspend fun rewriteBeat(beat: BeatId, before: String, after: String): EditResult =
            answer.also { if (it == EditResult.Made) made += Triple(beat, before, after) }
    }

    private class FixedModels(private val writer: DraftingModel?, private val reader: DraftingModel?) :
        ResolveStoryModels {
        override fun writer(story: StoryId): Flow<StoryModel?> = flowOf(writer?.let { StoryModel(it, own = false) })

        override fun reader(story: StoryId): Flow<DraftingModel?> = MutableStateFlow(reader)
    }

    private class Counting : IdGenerator {
        private var n = 0

        override fun next(): String = "id${++n}"
    }
}
