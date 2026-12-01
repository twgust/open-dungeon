package dev.opendungeon.feature.play.domain

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.context.Recap
import dev.opendungeon.domain.cover.Cover
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import java.math.BigDecimal

/** Where opening the story stands. */
public sealed interface Play {
    /** Reading the story. */
    public data object Opening : Play

    /** There is no story with this id, for example after it was removed. */
    public data object Missing : Play

    /** The story could not be read. Starting again tries again. */
    public data class Unreadable(val error: StorageError) : Play

    public data class Playing(val state: PlayState) : Play
}

/** Everything the play screen shows, already decided. Screens only render it. */
public data class PlayState(
    val story: StoryId,
    /** Oldest first, as shown: a turn being sent is already among them. */
    val beats: List<PlayBeat>,
    /** What a model is writing now: after the beats, or in place of the last one. */
    val writing: Writing?,
    val turn: TurnField,
    /** The direction waiting for the next beat, shown above the bar; `null` when there is none or it is being edited. */
    val guide: String?,
    /** The note or edit the player has open. An edit shows in place of its beat, a note above the bar. */
    val composer: ComposerState?,
    /** Retry is offered under the last beat. */
    val retryOffered: Boolean,
    /** Rewinding, taking the last beat back, is offered beside Continue. */
    val rewindOffered: Boolean = false,
    /** The last beat's versions, to look through, when it was written more than once and can be looked through now. */
    val versions: Versions? = null,
    /** Whether the latest change can be taken back, and the latest taken back made again. */
    val history: History = History(undo = false, redo = false),
    /** The line above the bar. */
    val status: Status?,
    val secondary: Secondary,
    val primary: Primary,
    /** How the story's beats are written, to show and change. Changing it is offered while nothing writes. */
    val style: StoryStyle = StoryStyle(),
    /** The model that writes the story, while one can; `null` while none is chosen or offered. */
    val model: ModelLine? = null,
    /** What writing has cost, once anything did. */
    val cost: Cost? = null,
    /** The story's revisable choices as they stand, to revise from. */
    val setup: SetupRevision = SetupRevision("", "", "", ContentLimits()),
    /** Where the story stood when the player left it, on return after a break, until put away or the story moves. */
    val recap: Recap? = null,
    /**
     * Where the next turn is played, once the story has told anything of it: everyone there perceives what the player
     * does and says, and nobody else does.
     */
    val scene: SceneLine? = null,
    /** Back was pressed while a model writes: leaving stops it, so the player is asked first. */
    val confirmingLeave: Boolean = false,
    /** The story's cover, painted the first time the story is opened. */
    val cover: CoverLine = CoverLine(),
)

/** A beat as shown. [mode] says how a turn was meant, so the page can set a line said apart from a thought. */
public data class PlayBeat(
    val id: BeatId,
    val kind: Beat.Kind,
    val text: String,
    val look: Look,
    val mode: TurnMode = TurnMode.Do,
    /**
     * For a turn said to some alone, from before who heard a line was left to the scene, their names; empty for every
     * other beat.
     */
    val to: List<String> = emptyList(),
) {
    public enum class Look {
        Plain,

        /** Set back while the player edits another beat or says what was wrong with the last one. */
        Faded,

        /** Open for editing: the composer's text shows in its place. */
        Editing,

        /** Being written again: what the model writes shows in its place. */
        Rewritten,
    }
}

/**
 * The scene the next turn is played in, as the player's character finds it.
 *
 * @property time when it is, in the story's own words; `null` while the story never said.
 * @property with who is there besides the player's character, by name; empty when they are alone.
 */
public data class SceneLine(val time: String?, val with: List<String>)

/** The model that writes the story by [name]; [own] when the player chose it for this story alone. */
public data class ModelLine(val name: String, val own: Boolean)

/**
 * What writing cost, in USD: [lastBeat] for every version of the last beat, `null` when the player wrote it or
 * OpenRouter never said, and [story] for every beat in play so far, taken back or not.
 */
public data class Cost(val lastBeat: BigDecimal?, val story: BigDecimal)

/** Which of a beat's versions shows: [shown] of [count], counted from 1. */
public data class Versions(val shown: Int, val count: Int)

/** What undo and redo would do now: [undo] takes back the latest change, [redo] makes the latest taken back again. */
public data class History(val undo: Boolean, val redo: Boolean)

/** What a model is writing. [text] is `null` until its first words arrive. */
public data class Writing(val again: Boolean, val text: String?)

/**
 * The player's next turn, and how it is meant. [enabled] is false while a model writes, so a turn is never typed
 * into a send, nor its mode changed under it.
 */
public data class TurnField(
    val text: String,
    val enabled: Boolean,
    val maxLength: Int,
    val mode: TurnMode = TurnMode.Do,
)

/** An open note or edit. [deletable] says an edited beat can be taken out of the story as it is, in one act. */
public data class ComposerState(val kind: Kind, val text: String, val maxLength: Int, val deletable: Boolean = false) {
    public enum class Kind {
        /** A direction for the next beat. */
        Guide,

        /** What was wrong with the last beat. */
        Reason,

        /** A beat edited in place. */
        Edit,
    }
}

/** The line above the bar: what is under way, what just changed with the way back from it, or what failed. */
public sealed interface Status {
    public data class Writing(val again: Boolean) : Status

    /** What just changed; [PlayState.history] says whether it can be taken back. */
    public data class Changed(val change: Change) : Status

    /** Writing failed and nothing in the story changed. [fix] is what the notice offers. */
    public data class Failed(val again: Boolean, val error: DraftingError, val fix: Fix) : Status

    public enum class Change {
        Added,
        Rewritten,
        Stopped,
        EditSaved,
        BeatDeleted,

        /** The last beat was taken back by rewinding. */
        Rewound,

        /** Another version of the last beat shows. */
        VersionShown,

        /** A change was taken back. */
        Undone,

        /** A change taken back was made again. */
        Redone,
    }

    public enum class Fix {
        TryAgain,

        /** No model is chosen, or no provider of it takes the settings: another model or tuning helps. */
        ChooseModel,
    }
}

/** The bar's left button. */
public sealed interface Secondary {
    /** Opens the direction; [replacing] when one is already given. */
    public data class Guide(val replacing: Boolean, val enabled: Boolean) : Secondary

    /** Closes the open composer. */
    public data object Cancel : Secondary
}

/** The bar's main button, and what it does. */
public sealed interface Primary {
    /** Continue, or Send when the player wrote a turn. The model writes either way. */
    public data class Advance(val sends: Boolean) : Primary

    /** Uses the open composer. Faded until there is something to use. */
    public data class Submit(val action: SubmitAction, val enabled: Boolean) : Primary

    /** Stops the model writing. */
    public data object Stop : Primary
}

public enum class SubmitAction {
    AddGuide,
    UpdateGuide,

    /** Writes the last beat again, for the reason given. The model writes. */
    Retry,
    Save,

    /** Saving an emptied beat removes it. */
    DeleteBeat,
}

/** The player's answer to being asked whether to leave while a model writes. */
public enum class LeaveAnswer {
    /** The writing goes on. */
    Stay,

    /** The writing stops, keeping nothing of it, and the story is left. */
    Leave,
}

/** Something the session decided that is not part of its state. */
public sealed interface PlayOutcome {
    /** The story was left. Everything in it, typed text included, is saved. */
    public data object Left : PlayOutcome

    /** Something the player did could not be kept. The state already shows the story as it was before. */
    public data class Failed(val failure: PlayFailure) : PlayOutcome

    /** A tap that cannot be followed now, said back so it never goes unanswered. */
    public data class Refused(val reason: Refusal) : PlayOutcome
}

public sealed interface PlayFailure {
    /** The story could not be written. Typed text stays on screen and is saved with the next change. */
    public data class Storage(val error: StorageError) : PlayFailure

    /** A rule failed in a way no rule should. The verb changed nothing; [cause] is kept for diagnosis. */
    public data class Unexpected(val cause: Exception) : PlayFailure
}

public enum class Refusal {
    /** A beat was tapped while a model writes. */
    StopFirst,

    /** Another beat was tapped while an edit with changes is open. */
    FinishEditFirst,
}

/**
 * The story's cover: [image] once one was kept, [painting] while one is painted, and [failed] when the last painting
 * did not come to one. Painting anew is offered while none is painted.
 */
public data class CoverLine(val image: Cover? = null, val painting: Boolean = false, val failed: Boolean = false)
