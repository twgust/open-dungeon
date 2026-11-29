package dev.opendungeon.domain.assistant

import dev.opendungeon.core.model.ModelParameter
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.ToolGenerator
import dev.opendungeon.domain.generation.ToolMessage
import dev.opendungeon.domain.generation.ToolReply
import dev.opendungeon.domain.generation.ToolRequest
import dev.opendungeon.domain.ledger.StoryLedgers
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Inject
@ContributesBinding(AppScope::class)
public class DefaultStoryAssistantFactory(
    private val ledgers: StoryLedgers,
    private val stories: StoryRepository,
    private val models: ResolveStoryModels,
    private val generator: ToolGenerator,
    private val ids: IdGenerator,
) : StoryAssistant.Factory {
    override fun create(scope: CoroutineScope, edits: StoryEdits): StoryAssistant =
        DefaultStoryAssistant(scope, edits, ledgers, ProposalWriter(ledgers, stories), models, generator, ids)
}

/**
 * Each request is a loop: the model is shown the story afresh, proposes changes by calling tools, is told what each
 * call proposed, and goes on until it stops calling them or [MAX_ROUNDS] is reached. The conversation carries over
 * from one request to the next as what was said, while the tools' handles are given anew each time.
 */
internal class DefaultStoryAssistant(
    private val scope: CoroutineScope,
    private val edits: StoryEdits,
    private val ledgers: StoryLedgers,
    private val writer: ProposalWriter,
    private val models: ResolveStoryModels,
    private val generator: ToolGenerator,
    ids: IdGenerator,
) : StoryAssistant {

    private val tools = AssistantTools(ids)
    private val mutableState = MutableStateFlow(AssistantState())
    override val state: StateFlow<AssistantState> = mutableState.asStateFlow()

    private var story: StoryId? = null
    private var following: Job? = null
    private var request: Job? = null
    private var choice: Choice = Choice.NoModel

    /** What was said, oldest first, replayed with each request. */
    private val history = mutableListOf<ToolMessage>()
    private var lastProposal = 0
    private val writes = Mutex()

    override fun open(story: StoryId) {
        if (story == this.story) return
        following?.cancel()
        request?.cancel()
        this.story = story
        history.clear()
        mutableState.value = AssistantState()
        following = scope.launch {
            combine(models.writer(story), models.reader(story)) { writer, reader ->
                choose(writer?.drafting, reader)
            }.collect { chosen ->
                choice = chosen
                mutableState.update { it.copy(model = (chosen as? Choice.Ready)?.model?.model?.name) }
            }
        }
    }

    override fun ask(text: String) {
        val story = story ?: return
        val words = text.trim().take(StoryAssistant.MAX_ASK_LENGTH).trim()
        if (words.isEmpty() || mutableState.value.working) return
        val model = when (val chosen = choice) {
            Choice.NoModel -> return notify(AssistantNotice.NoModel)
            is Choice.NoTools -> return notify(AssistantNotice.NoTools(chosen.model))
            is Choice.Ready -> chosen.model
        }
        mutableState.update {
            it.copy(lines = it.lines + AssistantLine.Player(words), working = true, notice = null)
        }
        request = scope.launch {
            val said = mutableListOf<String>()
            try {
                converse(story, model, words, said)
            } finally {
                history += ToolMessage.Chat(ChatMessage.User(words))
                if (said.isNotEmpty()) history += ToolMessage.Chat(ChatMessage.Assistant(said.joinToString("\n\n")))
                mutableState.update { it.copy(working = false) }
            }
        }
    }

    override fun approve(proposal: ProposalId) {
        val story = story ?: return
        scope.launch {
            writes.withLock {
                val pending = mutableState.value.proposal(proposal)?.takeIf { it.state == ProposalState.Pending }
                    ?: return@withLock
                when (val written = writer.write(story, pending.change, edits)) {
                    is Outcome.Failure -> notify(AssistantNotice.Storage(written.error))
                    is Outcome.Success -> when (written.value) {
                        EditResult.Made -> settle(proposal, ProposalState.Applied)
                        EditResult.Outdated -> settle(proposal, ProposalState.Outdated)
                        EditResult.Busy -> notify(AssistantNotice.WaitForBeat)
                        EditResult.Failed -> Unit
                    }
                }
            }
        }
    }

    override fun reject(proposal: ProposalId) {
        if (mutableState.value.proposal(proposal)?.state == ProposalState.Pending) {
            settle(proposal, ProposalState.Rejected)
        }
    }

    override fun stop() {
        request?.cancel()
    }

    override fun dismiss() {
        mutableState.update { it.copy(notice = null) }
    }

    /** Runs the loop for [words], adding what the model says to [said] as it says it. */
    private suspend fun converse(story: StoryId, model: DraftingModel, words: String, said: MutableList<String>) {
        val read = ledgers(story).first() ?: return
        val frame = AssistantFrame(read)
        val conversation = mutableListOf<ToolMessage>(
            ToolMessage.Chat(ChatMessage.System(frame.prompt(mutableState.value.proposals))),
        )
        conversation += history
        conversation += ToolMessage.Chat(ChatMessage.User(words))
        repeat(MAX_ROUNDS) {
            val request = ToolRequest(model.model, conversation.toList(), tools.specs, model.tuning)
            when (val next = generator.next(request)) {
                is Outcome.Failure -> return notify(AssistantNotice.Failed(next.error))
                is Outcome.Success -> {
                    val reply = next.value
                    hear(reply, said)
                    if (reply.calls.isEmpty()) return
                    conversation += answer(reply, frame)
                    if (reply.cutOff) return
                }
            }
        }
        notify(AssistantNotice.TooLong)
    }

    /** Takes in what [reply] said and cost. */
    private fun hear(reply: ToolReply, said: MutableList<String>) {
        val text = reply.text.trim()
        if (text.isNotEmpty()) said += text
        mutableState.update { state ->
            state.copy(
                lines = if (text.isEmpty()) state.lines else state.lines + AssistantLine.Assistant(text),
                spent = reply.usage?.cost?.let(state.spent::plus) ?: state.spent,
            )
        }
    }

    /** Proposes what each of [reply]'s calls asks for, and gives the reply and the calls' results to go on with. */
    private fun answer(reply: ToolReply, frame: AssistantFrame): List<ToolMessage> {
        val results = reply.calls.map { call ->
            val content = when (val proposed = tools.propose(call, frame)) {
                is Outcome.Failure -> "Not proposed: ${proposed.error}."
                is Outcome.Success -> {
                    val id = ProposalId(++lastProposal)
                    mutableState.update {
                        it.copy(
                            proposals = it.proposals + Proposal(id, proposed.value),
                            lines = it.lines + AssistantLine.Proposed(id),
                        )
                    }
                    "Proposed as change ${id.value}; the player will review it."
                }
            }
            ToolMessage.Result(call.id, call.tool, content)
        }
        return listOf(ToolMessage.Calls(reply.text, reply.calls)) + results
    }

    private fun settle(proposal: ProposalId, to: ProposalState) = mutableState.update { state ->
        state.copy(proposals = state.proposals.map { if (it.id == proposal) it.copy(state = to) else it })
    }

    private fun notify(notice: AssistantNotice) = mutableState.update { it.copy(notice = notice) }

    /** Which model assists: one that can call tools, the story's writer first, else its reader. */
    private sealed interface Choice {
        data object NoModel : Choice

        data class NoTools(val model: String) : Choice

        data class Ready(val model: DraftingModel) : Choice
    }

    private fun choose(writer: DraftingModel?, reader: DraftingModel?): Choice = when {
        writer?.callsTools() == true -> Choice.Ready(writer)
        reader?.callsTools() == true -> Choice.Ready(reader)
        writer != null -> Choice.NoTools(writer.model.name)
        else -> Choice.NoModel
    }

    private fun DraftingModel.callsTools() = ModelParameter.Known.Tools in model.supportedParameters

    companion object {
        /** Rounds of tool calls a request may take: enough for a few changes, each corrected once. */
        const val MAX_ROUNDS = 6
    }
}
