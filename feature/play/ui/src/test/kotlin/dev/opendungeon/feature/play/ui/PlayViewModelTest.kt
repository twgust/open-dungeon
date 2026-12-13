package dev.opendungeon.feature.play.ui

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.assistant.AssistantState
import dev.opendungeon.domain.assistant.EditResult
import dev.opendungeon.domain.assistant.ProposalId
import dev.opendungeon.domain.assistant.StoryAssistant
import dev.opendungeon.domain.assistant.StoryEdits
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.feature.play.domain.ChronicleBook
import dev.opendungeon.feature.play.domain.ChronicleState
import dev.opendungeon.feature.play.domain.LeaveAnswer
import dev.opendungeon.feature.play.domain.Play
import dev.opendungeon.feature.play.domain.PlayFailure
import dev.opendungeon.feature.play.domain.PlayOutcome
import dev.opendungeon.feature.play.domain.PlaySession
import dev.opendungeon.feature.play.domain.Refusal
import dev.opendungeon.feature.play.domain.Sampler
import dev.opendungeon.feature.play.domain.SummaryLine
import dev.opendungeon.feature.play.domain.TuneStory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
class PlayViewModelTest {

    /** Records the verbs it is called with, and lets a test push state and outcomes. */
    private class RecordingSession : PlaySession {
        val calls = mutableListOf<String>()
        override val state = MutableStateFlow<Play>(Play.Opening)
        val outcomeChannel = Channel<PlayOutcome>(Channel.UNLIMITED)
        override val outcomes: Flow<PlayOutcome> = outcomeChannel.receiveAsFlow()

        override fun start(story: StoryId) = record("start(${story.value})")

        override fun typeTurn(text: String) = record("typeTurn($text)")

        override fun chooseMode(mode: TurnMode) = record("chooseMode($mode)")

        override fun moveInOrOut(person: CharacterId) = record("moveInOrOut(${person.value})")

        override fun advance() = record("advance")

        override fun narrate(lead: BeatLead) = record("narrate $lead")

        override fun retry() = record("retry")

        override fun openGuide() = record("openGuide")

        override fun openReason() = record("openReason")

        override fun editBeat(beat: BeatId) = record("editBeat(${beat.value})")

        override fun typeNote(text: String) = record("typeNote($text)")

        override fun submit() = record("submit")

        override fun deleteBeat() = record("deleteBeat")

        override fun rewind() = record("rewind")

        override fun rewindTo(caret: Int) = record("rewindTo($caret)")

        override fun cancel() = record("cancel")

        override fun removeGuide() = record("removeGuide")

        override fun stop() = record("stop")

        override fun undo() = record("undo")

        override fun redo() = record("redo")

        override fun setStyle(style: StoryStyle) = record("setStyle(${style.length})")

        override fun reviseSetup(revision: SetupRevision) = record("reviseSetup(${revision.essentials})")

        override fun setLimits(limits: ContentLimits) = record("setLimits(${limits.desire})")

        override fun repaintCover() = record("repaintCover")

        override fun previousVersion() = record("previousVersion")

        override fun nextVersion() = record("nextVersion")

        override fun tryAgain() = record("tryAgain")

        override fun dismissFailure() = record("dismissFailure")

        override fun back() = record("back")

        override fun answerLeave(answer: LeaveAnswer) = record("answerLeave($answer)")

        override suspend fun reviseSetup(before: SetupRevision, after: SetupRevision) = EditResult.Made

        override suspend fun rewriteBeat(beat: BeatId, before: String, after: String) = EditResult.Made

        private fun record(call: String) {
            calls += call
        }
    }

    /** Records into the session's calls, so the order across both shows. */
    private inner class RecordingAssistant : StoryAssistant {
        override val state = MutableStateFlow(AssistantState())

        override fun open(story: StoryId) = record("open(${story.value})")

        override fun ask(text: String) = record("ask($text)")

        override fun approve(proposal: ProposalId) = record("approve(${proposal.value})")

        override fun reject(proposal: ProposalId) = record("reject(${proposal.value})")

        override fun stop() = record("stopAssisting")

        override fun dismiss() = record("dismissAssistant")

        private fun record(call: String) {
            session.calls += call
        }
    }

    private val session = RecordingSession()
    private val factory = PlaySession.Factory { _: CoroutineScope -> session }
    private val assistant = RecordingAssistant()
    private var edits: StoryEdits? = null
    private val assistants = StoryAssistant.Factory { _, given ->
        edits = given
        assistant
    }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    /** Records each verb, and shows and fails as told. */
    private val book = object : ChronicleBook {
        val calls = mutableListOf<String>()
        override val state = MutableStateFlow(ChronicleState())
        val failureChannel = Channel<PlayFailure>(Channel.UNLIMITED)
        override val failures: Flow<PlayFailure> = failureChannel.receiveAsFlow()

        override fun open(story: StoryId) {
            calls += "open(${story.value})"
        }

        override fun rewrite(passage: PassageId, text: String) {
            calls += "rewrite(${passage.value}, $text)"
        }

        override fun add(text: String) {
            calls += "add($text)"
        }

        override fun capture() {
            calls += "capture"
        }

        override fun resummarize() {
            calls += "resummarize"
        }

        override fun condense() {
            calls += "condense"
        }
    }

    private val books = ChronicleBook.Factory { book }

    /** Tunes as told, failing with [failure] while it is set. */
    private val tunings = object : TuneStory {
        val calls = mutableListOf<String>()
        var failure: PlayFailure? = null

        override suspend fun invoke(story: StoryId, sampler: Sampler, value: Double): PlayFailure? {
            calls += "${story.value}: $sampler $value"
            return failure
        }
    }

    /** One of each intent the screen sends, in an order a player could. */
    private val everyIntent = listOf(
        PlayIntent.Open(StoryId("salt")),
        PlayIntent.TypeTurn("I wait."),
        PlayIntent.ChooseMode(TurnMode.Say),
        PlayIntent.Advance,
        PlayIntent.Narrate(BeatLead.DescribeScene),
        PlayIntent.OpenGuide,
        PlayIntent.OpenReason,
        PlayIntent.Rewind,
        PlayIntent.EditBeat(BeatId("b2")),
        PlayIntent.TypeNote("Too neat."),
        PlayIntent.Submit,
        PlayIntent.DeleteBeat,
        PlayIntent.RewindTo(12),
        PlayIntent.Cancel,
        PlayIntent.RemoveGuide,
        PlayIntent.SetStyle(StoryStyle(length = StoryStyle.Length.Long)),
        PlayIntent.Stop,
        PlayIntent.Undo,
        PlayIntent.Redo,
        PlayIntent.PreviousVersion,
        PlayIntent.NextVersion,
        PlayIntent.TryAgain,
        PlayIntent.DismissFailure,
        PlayIntent.Back,
        PlayIntent.AnswerLeave(LeaveAnswer.Stay),
        PlayIntent.AnswerLeave(LeaveAnswer.Leave),
    )

    /** The session verbs [everyIntent] reaches, in order: opening a story also opens its assistant. */
    private val everyVerb = listOf(
        "start(salt)",
        "open(salt)",
        "typeTurn(I wait.)",
        "chooseMode(Say)",
        "advance",
        "narrate DescribeScene",
        "openGuide",
        "openReason",
        "rewind",
        "editBeat(b2)",
        "typeNote(Too neat.)",
        "submit",
        "deleteBeat",
        "rewindTo(12)",
        "cancel",
        "removeGuide",
        "setStyle(Long)",
        "stop",
        "undo",
        "redo",
        "previousVersion",
        "nextVersion",
        "tryAgain",
        "dismissFailure",
        "back",
        "answerLeave(Stay)",
        "answerLeave(Leave)",
    )

    @Test
    fun `each intent reaches its verb unchanged`() {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        assertEquals(emptyList(), session.calls, "nothing opens until the screen does")

        everyIntent.forEach(viewModel::onIntent)

        assertEquals(everyVerb, session.calls)
    }

    @Test
    fun `the chronicle's intents reach the book, and its state and failures come back`() = runTest {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        viewModel.effects.test {
            listOf(
                PlayIntent.Open(StoryId("salt")),
                PlayIntent.RewritePassage(PassageId("p"), "Named Slippa."),
                PlayIntent.AddToChronicle("Slippa ran."),
                PlayIntent.Capture,
                PlayIntent.Resummarize,
                PlayIntent.Condense,
            ).forEach(viewModel::onIntent)
            val busy = ChronicleState(busy = true, model = SummaryLine("Cheap", chosen = true))
            book.state.value = busy
            book.failureChannel.send(PlayFailure.Storage(StorageError.Full))

            assertEquals(PlayEffect.ShowFailure(PlayFailure.Storage(StorageError.Full)), awaitItem())
            assertEquals(busy, viewModel.state.value.chronicle)
        }
        assertEquals(
            listOf("open(salt)", "rewrite(p, Named Slippa.)", "add(Slippa ran.)", "capture", "resummarize", "condense"),
            book.calls,
        )
    }

    @Test
    fun `the assistant's intents reach it, and it changes the story through play`() {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        listOf(
            PlayIntent.Ask("Someone new"),
            PlayIntent.Approve(ProposalId(1)),
            PlayIntent.Reject(ProposalId(2)),
            PlayIntent.StopAssisting,
            PlayIntent.DismissAssistantNotice,
        ).forEach(viewModel::onIntent)

        assertEquals(
            listOf("ask(Someone new)", "approve(1)", "reject(2)", "stopAssisting", "dismissAssistant"),
            session.calls,
        )
        assertSame(session, edits, "The assistant changes the setup and beats through play")
    }

    @Test
    fun `the assistant's state reaches the screen beside play's`() {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        val helping = AssistantState(model = "Tooled", working = true)
        assistant.state.value = helping
        assertEquals(PlayUiState(Play.Opening, helping), viewModel.state.value)
    }

    @Test
    fun `the session's state reaches the screen unchanged`() {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        assertEquals(PlayUiState(Play.Opening), viewModel.state.value)

        session.state.value = Play.Missing

        assertEquals(PlayUiState(Play.Missing), viewModel.state.value)
    }

    @Test
    fun `outcomes become effects carrying them`() = runTest {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        val failure = PlayFailure.Storage(StorageError.Full)

        viewModel.effects.test {
            session.outcomeChannel.send(PlayOutcome.Left)
            assertEquals(PlayEffect.Leave, awaitItem())
            session.outcomeChannel.send(PlayOutcome.Failed(failure))
            assertEquals(PlayEffect.ShowFailure(failure), awaitItem())
            session.outcomeChannel.send(PlayOutcome.Refused(Refusal.StopFirst))
            assertEquals(PlayEffect.ShowRefusal(Refusal.StopFirst), awaitItem())
        }
    }

    @Test
    fun `a tuning goes to the open story's writer, and only a failure comes back`() = runTest {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)
        viewModel.effects.test {
            viewModel.onIntent(PlayIntent.Tune(Sampler.TopK, 200.0))
            viewModel.onIntent(PlayIntent.Open(StoryId("salt")))
            viewModel.onIntent(PlayIntent.Tune(Sampler.TopK, 200.0))
            tunings.failure = PlayFailure.Storage(StorageError.Full)
            viewModel.onIntent(PlayIntent.Tune(Sampler.Temperature, 0.7))

            assertEquals(PlayEffect.ShowFailure(PlayFailure.Storage(StorageError.Full)), awaitItem())
            assertEquals(listOf("salt: TopK 200.0", "salt: Temperature 0.7"), tunings.calls)
        }
    }

    @Test
    fun `revising the setup, setting limits and painting the cover anew reach their verbs`() {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)

        viewModel.onIntent(PlayIntent.ReviseSetup(SetupRevision("", "Salt.", ContentLimits())))
        viewModel.onIntent(PlayIntent.SetLimits(ContentLimits(desire = ContentLimits.Desire.AllTheWay)))
        viewModel.onIntent(PlayIntent.RepaintCover)

        assertEquals(
            listOf("reviseSetup(Salt.)", "setLimits(AllTheWay)", "repaintCover"),
            session.calls,
        )
    }

    @Test
    fun `asking for another model opens the models, and asks the session nothing`() = runTest {
        val viewModel = PlayViewModel(factory, assistants, books, tunings)

        viewModel.effects.test {
            viewModel.onIntent(PlayIntent.ChooseModel)
            assertEquals(PlayEffect.OpenModels, awaitItem())
            viewModel.onIntent(PlayIntent.ChooseStoryModel)
            assertEquals(PlayEffect.OpenStoryModel, awaitItem())
            viewModel.onIntent(PlayIntent.ChooseSummaryModel)
            assertEquals(PlayEffect.OpenSummaryModel, awaitItem())
        }
        assertEquals(emptyList(), session.calls)
    }
}
