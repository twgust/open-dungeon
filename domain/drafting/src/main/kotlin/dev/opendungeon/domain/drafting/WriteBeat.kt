package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.drafting.author.WriteAuthored
import dev.opendungeon.domain.drafting.ensemble.WriteMove
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** What the player asked a model to write in play. */
public sealed interface BeatAsk {
    /** The player's direction for the beat, if they gave one. Never part of the story. */
    public val guide: String?

    /** What the beat is to do: carry on, or something the player asked the narrator to bring. */
    public val lead: BeatLead

    /**
     * The beat after the story's last one: the narrator's, or, in a story told by its cast, the move [cue] plans.
     */
    public data class Next(
        override val guide: String? = null,
        override val lead: BeatLead = BeatLead.People,
        val cue: Cue? = null,
    ) : BeatAsk

    /**
     * The story's last beat again, which must be one a model wrote. [reason] is what the player asked of the new
     * version, if they said: what to change, or what to do instead. It is followed like a direction.
     */
    public data class Again(
        override val guide: String? = null,
        val reason: String? = null,
        override val lead: BeatLead = BeatLead.People,
    ) : BeatAsk
}

/** Writes a beat of a story in play, streaming as it writes. */
public interface WriteBeat {
    /**
     * A cold flow: nothing is requested until it is collected, and cancelling the collector cancels the
     * request. It ends with exactly one [WritingProgress.Written] or [WritingProgress.Failed]. Every text it
     * reports is the whole beat so far, exactly as the model wrote it, trimmed.
     */
    public operator fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress>

    /** What [invoke] sends for the same [story], [ask] and [model], to read as the narrator does. */
    public fun context(story: Story, ask: BeatAsk, model: DraftingModel): SentContext

    /**
     * Does ahead, while the player reads [story]'s last beat and types, what the next beat can start before their
     * turn, so it is written sooner. Never needed: a beat does for itself what was not done ahead. Nothing by default.
     */
    public suspend fun prepare(story: Story, model: DraftingModel) {}
}

/**
 * What a narrator was sent for a beat, as AI Dungeon's View Context shows it: its instructions, if they had room, and
 * the text it carries on from, with their [tokens] as counted against the story's [budget].
 */
public data class SentContext(val instructions: String?, val text: String, val tokens: Int, val budget: Int)

/**
 * A move of a turn told by the cast, a [BeatAsk.Next] with a cue or the last beat again when it has one, is written by
 * [WriteMove] from ensemble mode's own prompts. A beat of a story told by its author is planned, then narrated, by
 * [WriteAuthored]. Any other beat:
 *
 * One narrator writes the whole beat in one call, from what [AssembleContext] sends alone, with the player's tuning as
 * it is. The narrator is asked to pace the beat to the story's length, and a beat that runs past it anyway is ended
 * as it streams, never capped by tokens: see [BeatEnd]. The story's context is what it is sent, cut to what the model
 * holds beside its answer.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteBeat(
    private val generator: TextGenerator,
    private val assemble: AssembleContext,
    private val moves: WriteMove,
    private val authored: WriteAuthored,
) : WriteBeat {

    override fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> = flow {
        val cue = cueOf(story, ask)
        if (cue != null) {
            emitAll(moves(story, upTo(story, ask), cue, ask, model))
        } else if (story.style.staging == Staging.Authored) {
            emitAll(authored(story, upTo(story, ask), ask, model))
        } else {
            val call = call(story, ask, model)
            emitAll(generator.writing(call.request, call.window))
        }
    }

    /** A story told by its author has its situation read ahead; any other beat has nothing to do before the turn. */
    override suspend fun prepare(story: Story, model: DraftingModel) {
        if (story.style.staging == Staging.Authored) authored.prepare(story, model)
    }

    override fun context(story: Story, ask: BeatAsk, model: DraftingModel): SentContext {
        val cue = cueOf(story, ask)
        if (cue != null) {
            val request = moves.request(story, upTo(story, ask), cue, ask, model)
            return sent(request.messages, model.model.contextLength ?: story.style.context)
        }
        if (story.style.staging == Staging.Authored) {
            val messages = authored.request(story, upTo(story, ask), ask, model)
            return sent(messages, model.model.contextLength ?: story.style.context)
        }
        val (request, budget) = call(story, ask, model)
        return sent(request.messages, budget)
    }

    private fun sent(messages: List<ChatMessage>, budget: Int): SentContext {
        val instructions = messages.filterIsInstance<ChatMessage.System>().singleOrNull()?.text
        val text = messages.filterIsInstance<ChatMessage.User>().joinToString("\n\n") { it.text }
        val tokens = listOfNotNull(instructions, text).sumOf(ContextRules::tokens)
        return SentContext(instructions, text, tokens, budget)
    }

    /** The move [ask] asks for: the one it plans, or the one the last beat was, written again. */
    private fun cueOf(story: Story, ask: BeatAsk): Cue? = when (ask) {
        is BeatAsk.Next -> ask.cue
        is BeatAsk.Again -> story.beats.last().cue
    }

    /** How many of the story's beats the beat is written after. */
    private fun upTo(story: Story, ask: BeatAsk): Int = when (ask) {
        is BeatAsk.Next -> story.beats.size
        is BeatAsk.Again -> {
            require(story.beats.last().kind == Beat.Kind.Narration) { "Only a beat a model wrote is written again" }
            story.beats.size - 1
        }
    }

    /** The request for the beat, with the budget it was assembled within. */
    private fun call(story: Story, ask: BeatAsk, model: DraftingModel): Call {
        val upTo = upTo(story, ask)
        val window = WordWindow.of(story.style.length)
        val tuning = model.tuning
        val reply = ContextRules.replyTokens(window)
        val held = model.model.contextLength?.let { it - (tuning.maxTokens ?: reply) }
        val budget = (held?.let { minOf(story.style.context, it) } ?: story.style.context).coerceAtLeast(0)
        val request = TextRequest(
            model = model.model,
            messages = assemble(story, upTo, ask, budget),
            tuning = tuning,
            sessionId = story.id.value,
        )
        return Call(request, budget, window)
    }

    private data class Call(val request: TextRequest, val budget: Int, val window: WordWindow)
}
