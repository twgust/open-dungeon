package dev.opendungeon.feature.play.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.assistant.StoryAssistant
import dev.opendungeon.feature.play.domain.ChronicleBook
import dev.opendungeon.feature.play.domain.Play
import dev.opendungeon.feature.play.domain.PlayOutcome
import dev.opendungeon.feature.play.domain.PlaySession
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * A translator: intents go to the session, the assistant and the chronicle as verbs, their state comes back as UI
 * state, their outcomes as effects. Every rule and every choice of what to show lives in them.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PlayViewModel(
    sessionFactory: PlaySession.Factory,
    assistantFactory: StoryAssistant.Factory,
    chronicleFactory: ChronicleBook.Factory,
) : MviViewModel<PlayUiState, PlayIntent, PlayEffect>(PlayUiState(Play.Opening)) {

    private val session = sessionFactory.create(viewModelScope)

    /** Makes its changes to the setup and beats through play, so they can be taken back like the player's own. */
    private val assistant = assistantFactory.create(viewModelScope, edits = session)

    private val chronicle = chronicleFactory.create(viewModelScope)

    init {
        session.state.onEach { play -> reduce { copy(play = play) } }.launchIn(viewModelScope)
        assistant.state.onEach { helping -> reduce { copy(assistant = helping) } }.launchIn(viewModelScope)
        chronicle.state.onEach { kept -> reduce { copy(chronicle = kept) } }.launchIn(viewModelScope)
        session.outcomes.onEach { sendEffect(it.toEffect()) }.launchIn(viewModelScope)
        chronicle.failures.onEach { sendEffect(PlayEffect.ShowFailure(it)) }.launchIn(viewModelScope)
    }

    override fun onIntent(intent: PlayIntent) = when (intent) {
        is PlayIntent.Open -> {
            session.start(intent.story)
            chronicle.open(intent.story)
            assistant.open(intent.story)
        }
        is PlayIntent.TypeTurn -> session.typeTurn(intent.text)
        is PlayIntent.ChooseMode -> session.chooseMode(intent.mode)
        is PlayIntent.MoveInOrOut -> session.moveInOrOut(intent.person)
        PlayIntent.Advance -> session.advance()
        is PlayIntent.Narrate -> session.narrate(intent.lead)
        PlayIntent.OpenReason -> session.openReason()
        PlayIntent.Rewind -> session.rewind()
        PlayIntent.OpenGuide -> session.openGuide()
        is PlayIntent.EditBeat -> session.editBeat(intent.beat)
        is PlayIntent.TypeNote -> session.typeNote(intent.text)
        PlayIntent.Submit -> session.submit()
        PlayIntent.DeleteBeat -> session.deleteBeat()
        is PlayIntent.RewindTo -> session.rewindTo(intent.caret)
        PlayIntent.Cancel -> session.cancel()
        PlayIntent.RemoveGuide -> session.removeGuide()
        PlayIntent.Stop -> session.stop()
        is PlayIntent.SetStyle -> session.setStyle(intent.style)
        is PlayIntent.ReviseSetup -> session.reviseSetup(intent.revision)
        PlayIntent.RepaintCover -> session.repaintCover()
        is PlayIntent.RewritePassage -> chronicle.rewrite(intent.passage, intent.text)
        is PlayIntent.AddToChronicle -> chronicle.add(intent.text)
        PlayIntent.Resummarize -> chronicle.resummarize()
        PlayIntent.Condense -> chronicle.condense()
        PlayIntent.Undo -> session.undo()
        PlayIntent.Redo -> session.redo()
        PlayIntent.PreviousVersion -> session.previousVersion()
        PlayIntent.NextVersion -> session.nextVersion()
        PlayIntent.TryAgain -> session.tryAgain()
        PlayIntent.DismissFailure -> session.dismissFailure()
        // Choosing a model is the models screen's work; going there is navigation, not a rule.
        PlayIntent.ChooseModel -> sendEffect(PlayEffect.OpenModels)
        PlayIntent.ChooseStoryModel -> sendEffect(PlayEffect.OpenStoryModel)
        PlayIntent.ChooseCoverModel -> sendEffect(PlayEffect.OpenCoverModel)
        PlayIntent.ChooseSummaryModel -> sendEffect(PlayEffect.OpenSummaryModel)
        PlayIntent.OpenPeople -> sendEffect(PlayEffect.OpenPeople)
        PlayIntent.Back -> session.back()
        is PlayIntent.AnswerLeave -> session.answerLeave(intent.answer)
        is PlayIntent.Ask -> assistant.ask(intent.text)
        is PlayIntent.Approve -> assistant.approve(intent.proposal)
        is PlayIntent.Reject -> assistant.reject(intent.proposal)
        PlayIntent.StopAssisting -> assistant.stop()
        PlayIntent.DismissAssistantNotice -> assistant.dismiss()
    }

    private fun PlayOutcome.toEffect(): PlayEffect = when (this) {
        PlayOutcome.Left -> PlayEffect.Leave
        is PlayOutcome.Failed -> PlayEffect.ShowFailure(failure)
        is PlayOutcome.Refused -> PlayEffect.ShowRefusal(reason)
    }
}
