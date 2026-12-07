package dev.opendungeon.feature.play.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.assistant.StoryAssistant
import dev.opendungeon.domain.story.RewritePassage
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.play.domain.Play
import dev.opendungeon.feature.play.domain.PlayFailure
import dev.opendungeon.feature.play.domain.PlayOutcome
import dev.opendungeon.feature.play.domain.PlaySession
import dev.opendungeon.feature.play.domain.TuneStory
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * A translator: intents go to the session as verbs, the session's state comes back as UI state, its
 * outcomes as effects. Every rule and every choice of what to show lives in the session, and in the use cases
 * beside it, such as rewriting what the chronicle says and tuning the model that writes.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PlayViewModel(
    sessionFactory: PlaySession.Factory,
    assistantFactory: StoryAssistant.Factory,
    private val rewritePassage: RewritePassage,
    private val tuneStory: TuneStory,
) : MviViewModel<PlayUiState, PlayIntent, PlayEffect>(PlayUiState(Play.Opening)) {

    private val session = sessionFactory.create(viewModelScope)

    /** Makes its changes to the setup and beats through play, so they can be taken back like the player's own. */
    private val assistant = assistantFactory.create(viewModelScope, edits = session)

    init {
        session.state.onEach { play -> reduce { copy(play = play) } }.launchIn(viewModelScope)
        assistant.state.onEach { helping -> reduce { copy(assistant = helping) } }.launchIn(viewModelScope)
        session.outcomes.onEach { sendEffect(it.toEffect()) }.launchIn(viewModelScope)
    }

    override fun onIntent(intent: PlayIntent) = when (intent) {
        is PlayIntent.Open -> {
            story = intent.story
            session.start(intent.story)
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
        is PlayIntent.SetLimits -> session.setLimits(intent.limits)
        is PlayIntent.Tune -> tune(intent)
        PlayIntent.RepaintCover -> session.repaintCover()
        is PlayIntent.RewritePassage -> rewrite(intent)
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
        PlayIntent.OpenPeople -> sendEffect(PlayEffect.OpenPeople)
        PlayIntent.Back -> session.back()
        is PlayIntent.AnswerLeave -> session.answerLeave(intent.answer)
        is PlayIntent.Ask -> assistant.ask(intent.text)
        is PlayIntent.Approve -> assistant.approve(intent.proposal)
        is PlayIntent.Reject -> assistant.reject(intent.proposal)
        PlayIntent.StopAssisting -> assistant.stop()
        PlayIntent.DismissAssistantNotice -> assistant.dismiss()
    }

    /** The story the screen shows, once it was opened. */
    private var story: StoryId? = null

    /** What is kept shows through the session, which follows the chronicle. */
    private fun rewrite(intent: PlayIntent.RewritePassage) = besideSession { open ->
        val rewritten = rewritePassage(open, intent.passage, intent.text)
        (rewritten as? Outcome.Failure)?.let { PlayFailure.Storage(it.error) }
    }

    /** What is kept shows through the session, which follows the model that writes. */
    private fun tune(intent: PlayIntent.Tune) = besideSession { open -> tuneStory(open, intent.sampler, intent.value) }

    /**
     * Runs [use], a use case beside the session, on the open story; only a failure is said here, a bug among them,
     * never left to take the app down.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun besideSession(use: suspend (StoryId) -> PlayFailure?) {
        val open = story ?: return
        viewModelScope.launch {
            val failure = try {
                use(open)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PlayFailure.Unexpected(e)
            }
            failure?.let { sendEffect(PlayEffect.ShowFailure(it)) }
        }
    }

    private fun PlayOutcome.toEffect(): PlayEffect = when (this) {
        PlayOutcome.Left -> PlayEffect.Leave
        is PlayOutcome.Failed -> PlayEffect.ShowFailure(failure)
        is PlayOutcome.Refused -> PlayEffect.ShowRefusal(reason)
    }
}
