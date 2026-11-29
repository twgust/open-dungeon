package dev.opendungeon.domain.assistant

import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import java.math.BigDecimal

/**
 * An assistant beside a story in play: the player asks in their own words, and a model with tools over the story's
 * cards, setup and beats proposes changes. Nothing is written until the player approves a proposal; each shows as a
 * diff first. Only a model whose catalog entry lists tools can assist.
 *
 * The conversation lives as long as the assistant: it is help at hand, not part of the story.
 */
public interface StoryAssistant {
    public val state: StateFlow<AssistantState>

    /** Follows [story]. Does nothing while it already does. */
    public fun open(story: StoryId)

    /** The player's request. Ignored while the assistant works on the last one, or when it is blank. */
    public fun ask(text: String)

    /** Writes [proposal], unless what it would change has changed since. */
    public fun approve(proposal: ProposalId)

    public fun reject(proposal: ProposalId)

    /** Stops the request under way; what it proposed so far stays. */
    public fun stop()

    /** Puts the notice away. */
    public fun dismiss()

    public fun interface Factory {
        /** An assistant that lives in [scope], making changes to what play holds through [edits]. */
        public fun create(scope: CoroutineScope, edits: StoryEdits): StoryAssistant
    }

    public companion object {
        /** Longest request: a few sentences of what the player wants. */
        public const val MAX_ASK_LENGTH: Int = 2_000
    }
}

/**
 * The changes play makes itself, since play holds the story's setup and beats while it is open: the assistant asks
 * play to make them, so they can be taken back like any other.
 */
public interface StoryEdits {
    /** Revises the story's setup to [after], while it still reads as [before]. */
    public suspend fun reviseSetup(before: SetupRevision, after: SetupRevision): EditResult

    /** Writes [after] as [beat]'s text, while it still reads [before]. */
    public suspend fun rewriteBeat(beat: BeatId, before: String, after: String): EditResult
}

/** What became of an edit play was asked to make. */
public enum class EditResult {
    Made,

    /** What it would change has changed or gone since: the story, the beat, or the words. */
    Outdated,

    /** A model is writing a beat, or the player is editing one: try again once they are done. */
    Busy,

    /** Play could not keep it, and tells the player why itself. */
    Failed,
}

/** What the assistant panel shows. */
public data class AssistantState(
    val lines: List<AssistantLine> = emptyList(),
    val proposals: List<Proposal> = emptyList(),
    /** A request is under way. */
    val working: Boolean = false,
    /** The model that assists, by name; `null` while none can. */
    val model: String? = null,
    /** What the conversation has cost, in USD, as OpenRouter charged it. */
    val spent: BigDecimal = BigDecimal.ZERO,
    val notice: AssistantNotice? = null,
) {
    public fun proposal(id: ProposalId): Proposal? = proposals.firstOrNull { it.id == id }
}

/** One line of the conversation, oldest first. */
public sealed interface AssistantLine {
    public data class Player(val text: String) : AssistantLine

    public data class Assistant(val text: String) : AssistantLine

    /** Where the assistant proposed [proposal], so the panel shows it in its place. */
    public data class Proposed(val proposal: ProposalId) : AssistantLine
}

/** Something the player should know, shown until put away or the next request. */
public sealed interface AssistantNotice {
    /** No model is chosen for the story. */
    public data object NoModel : AssistantNotice

    /** Neither the story's model nor the reader can call tools; [model] is the story's, by name. */
    public data class NoTools(val model: String) : AssistantNotice

    public data class Failed(val error: GenerationError) : AssistantNotice

    /** The model went on calling tools past the limit, and was stopped. */
    public data object TooLong : AssistantNotice

    /** A proposal could not be applied while a model writes a beat or a beat is being edited: approve it after. */
    public data object WaitForBeat : AssistantNotice

    public data class Storage(val error: StorageError) : AssistantNotice
}
