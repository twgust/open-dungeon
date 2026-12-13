package dev.opendungeon.feature.play.ui

import dev.opendungeon.domain.assistant.AssistantState
import dev.opendungeon.domain.assistant.ProposalId
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.feature.play.domain.ChronicleState
import dev.opendungeon.feature.play.domain.LeaveAnswer
import dev.opendungeon.feature.play.domain.Play
import dev.opendungeon.feature.play.domain.PlayFailure
import dev.opendungeon.feature.play.domain.Refusal
import dev.opendungeon.feature.play.domain.Sampler

/** What the play screen renders: the session's own state and the assistant's beside it, both already decided. */
data class PlayUiState(
    val play: Play,
    val assistant: AssistantState = AssistantState(),
    val chronicle: ChronicleState = ChronicleState(),
)

/** Everything the player does on the play screen, said as it happened. */
sealed interface PlayIntent {
    /** The screen is showing [story]. Opens it the first time, or again after it could not be read. */
    data class Open(val story: StoryId) : PlayIntent

    data class TypeTurn(val text: String) : PlayIntent

    /** The next turn is meant as [mode]: done, said, thought, or the story itself. */
    data class ChooseMode(val mode: TurnMode) : PlayIntent

    /** Moves [person] of the cast into the scene for the next turn, or out of it. */
    data class MoveInOrOut(val person: CharacterId) : PlayIntent

    /** Continue, or Send when a turn is typed. */
    data object Advance : PlayIntent

    /** Continue, or Send, with the narrator opening the next beat as [lead] says. */
    data class Narrate(val lead: BeatLead) : PlayIntent

    /** Opens the sheet for writing the last beat again, with an optional direction. */
    data object OpenReason : PlayIntent

    /** Takes the last beat back, one step. */
    data object Rewind : PlayIntent

    data object OpenGuide : PlayIntent

    data class EditBeat(val beat: BeatId) : PlayIntent

    data class TypeNote(val text: String) : PlayIntent

    data object Submit : PlayIntent

    /** Takes the beat open for editing out of the story, in one act. */
    data object DeleteBeat : PlayIntent

    /** Rewinds the story to [caret] in the beat open for editing, taking out everything after it. */
    data class RewindTo(val caret: Int) : PlayIntent

    data object Cancel : PlayIntent

    data object RemoveGuide : PlayIntent

    /** Every beat from now on is written in [style]. */
    data class SetStyle(val style: StoryStyle) : PlayIntent

    /** Every beat from now on is written within [limits]. */
    data class SetLimits(val limits: ContentLimits) : PlayIntent

    /** The model that writes is tuned with [sampler] let go at [value]. */
    data class Tune(val sampler: Sampler, val value: Double) : PlayIntent

    /** Every beat from now on is written under the setup as [revision] has it. */
    data class ReviseSetup(val revision: SetupRevision) : PlayIntent

    data object RepaintCover : PlayIntent

    /** The passage [passage] of what has happened so far, as the player rewrote it: a line per event. */
    data class RewritePassage(val passage: PassageId, val text: String) : PlayIntent

    /** Lines the player added after what has happened so far: a line per event. */
    data class AddToChronicle(val text: String) : PlayIntent

    /** Something significant just happened: read it into what has happened so far. */
    data object Capture : PlayIntent

    /** Summarize what has happened so far again, from the start. */
    data object Resummarize : PlayIntent

    /** Make what has happened so far shorter, now. */
    data object Condense : PlayIntent

    /** By the Stop button or by tapping the text being written. */
    data object Stop : PlayIntent

    data object Undo : PlayIntent

    data object Redo : PlayIntent

    /** The version of the last beat written before the one showing, by its arrow or a swipe. */
    data object PreviousVersion : PlayIntent

    /** The version written after the one showing, or a new one at the newest, by its arrow or a swipe. */
    data object NextVersion : PlayIntent

    data object TryAgain : PlayIntent

    data object DismissFailure : PlayIntent

    /** The failure says another model would help. */
    data object ChooseModel : PlayIntent

    /** Choose the model this story alone is written with, or let it use the one for every story again. */
    data object ChooseStoryModel : PlayIntent

    /** Choose the model that paints every story's cover. */
    data object ChooseCoverModel : PlayIntent

    /** Choose the model that keeps every story's summary, or let each story's own model keep it again. */
    data object ChooseSummaryModel : PlayIntent

    data object Back : PlayIntent

    data class AnswerLeave(val answer: LeaveAnswer) : PlayIntent

    /** The player asks the assistant for a change, in their own words. */
    data class Ask(val text: String) : PlayIntent

    data class Approve(val proposal: ProposalId) : PlayIntent

    data class Reject(val proposal: ProposalId) : PlayIntent

    /** Stop the assistant's request under way. */
    data object StopAssisting : PlayIntent

    /** Put away what the assistant noted. */
    data object DismissAssistantNotice : PlayIntent
}

sealed interface PlayEffect {
    /** The story was left, everything in it saved. */
    data object Leave : PlayEffect

    /** Open the models, to choose the one that writes. The story stays open beneath. */
    data object OpenModels : PlayEffect

    /** Open the choice of the model this story is written with. The story stays open beneath. */
    data object OpenStoryModel : PlayEffect

    data object OpenCoverModel : PlayEffect

    /** Open the choice of the model that keeps summaries. The story stays open beneath. */
    data object OpenSummaryModel : PlayEffect

    /** Something the player did could not be kept; the screen already shows it taken back. */
    data class ShowFailure(val failure: PlayFailure) : PlayEffect

    /** A tap that cannot be followed now, said back briefly so it never goes unanswered. */
    data class ShowRefusal(val reason: Refusal) : PlayEffect
}
