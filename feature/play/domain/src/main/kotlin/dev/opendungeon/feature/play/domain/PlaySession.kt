package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.assistant.StoryEdits
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Playing a story. Callers state what the player did; the session decides whether it is allowed, what it
 * changes, and what the screen offers next. Verbs that mean nothing in the current state are ignored, so
 * a double tap or a tap that lands late changes nothing.
 *
 * Verbs run one at a time in the order they were called, each against the story the previous one left.
 * A verb shows its result at once; if it cannot be kept, the state goes back and [outcomes] says why.
 */
@Suppress("TooManyFunctions") // One verb per thing the player can do; grouping them would only hide that.
public interface PlaySession : StoryEdits {

    public val state: StateFlow<Play>

    public val outcomes: Flow<PlayOutcome>

    /** Opens [story]. Does nothing while a story is open; after a failed open, tries again. */
    public fun start(story: StoryId)

    /** The player's next turn, as typed. Ignored while a model writes. */
    public fun typeTurn(text: String)

    /** How the next turn is meant: done, said, thought, or the story itself. Ignored while a model writes. */
    public fun chooseMode(mode: TurnMode)

    /**
     * Moves [person] of the cast into the scene for the next turn, or out of it, while the cast tells the story.
     * Ignored otherwise, and while a model writes.
     */
    public fun moveInOrOut(person: CharacterId)

    /**
     * Continue: the narrator writes the next beat, after the player's turn when they wrote one.
     */
    public fun advance()

    /** Continue with the narrator opening the next beat as [lead] says, after the player's turn when they wrote one. */
    public fun narrate(lead: BeatLead)

    /** The model writes the last beat again, when a model wrote it. */
    public fun retry()

    /** Opens the direction for the next beat, holding the one already given, if any. */
    public fun openGuide()

    /**
     * Opens the direction for writing the last beat again: what should change, followed like a guide. Submitting it
     * empty writes the beat again as it is.
     */
    public fun openReason()

    /** Takes the last beat out of the story, one step back; undo brings it back. A story keeps at least one beat. */
    public fun rewind()

    /** Opens [beat] for editing in place. */
    public fun editBeat(beat: BeatId)

    /** The open composer's text, as typed. */
    public fun typeNote(text: String)

    /** Uses the open composer: keeps the direction, writes the last beat again for the reason, or keeps the edit. */
    public fun submit()

    /**
     * Takes the beat open for editing out of the story, whatever the edit holds; undo brings it back. A story keeps at
     * least one beat.
     */
    public fun deleteBeat()

    /**
     * Rewinds the story to [caret] in the beat open for editing: its words before the caret are kept as edited, those
     * after and every beat after it are taken out, in one act; undo brings them back. Only where
     * [ComposerState.rewindable] offers it.
     */
    public fun rewindTo(caret: Int)

    /** Closes the open composer, keeping nothing of it. */
    public fun cancel()

    /**
     * Writes every beat from now on in [style], with its note, until it is changed again. A blank note is none.
     * Ignored while a model writes.
     */
    public fun setStyle(style: StoryStyle)

    /**
     * Revises the story's premise, tone, setting and limits as [revision] has them, for every beat from now on; the
     * beats before were written under the setup as it was. Ignored while a model writes.
     */
    public fun reviseSetup(revision: SetupRevision)

    /** Writes every beat from now on within [limits], the rest of the setup as it is. Ignored while a model writes. */
    public fun setLimits(limits: ContentLimits)

    /**
     * Tunes the model that writes the story: [sampler] at [value], for every story the model writes. Let go near
     * where it sits unset, it is unset again and the provider chooses. Ignored for a sampler the model does not take,
     * and while a model writes.
     */
    public fun tune(sampler: Sampler, value: Double)

    /** Paints the story's cover anew, in place of the one it has. Ignored while one is painted. */
    public fun repaintCover()

    /** Takes back the direction for the next beat. */
    public fun removeGuide()

    /** Stops the model writing. What it wrote so far is kept, and can be taken back. */
    public fun stop()

    /**
     * Takes back the latest change to the beats, one at a time, back through the session: what a model wrote,
     * an edit, a deletion, another version shown. The turn being typed and the direction stay as the player left
     * them, unless they are as the change left them.
     */
    public fun undo()

    /** Makes the latest change taken back again, until a new change is made. */
    public fun redo()

    /** Shows the version of the last beat written before the one showing. */
    public fun previousVersion()

    /** Shows the version of the last beat written after the one showing; at the newest, writes another. */
    public fun nextVersion()

    /** Asks again for what last failed. */
    public fun tryAgain()

    /** Puts away the failure, leaving the story as it is. */
    public fun dismissFailure()

    /** Leaves the story. While a model writes, it asks first: [PlayState.confirmingLeave]. */
    public fun back()

    /** Answers [PlayState.confirmingLeave]: staying lets the writing go on, leaving stops it and leaves. */
    public fun answerLeave(answer: LeaveAnswer)

    /** Makes a session whose work lives as long as [scope], typically a screen's. */
    public fun interface Factory {
        public fun create(scope: CoroutineScope): PlaySession
    }
}
