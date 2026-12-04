package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryStyle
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

    /** Everything the player asked of this beat, their direction and what they want different, or `null`. */
    public val direction: String?
        get() = listOfNotNull(guide, (this as? Again)?.reason).joinToString(" ").ifBlank { null }

    /** The beat after the story's last one. */
    public data class Next(override val guide: String? = null, override val lead: BeatLead = BeatLead.People) :
        BeatAsk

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
}

/**
 * What a narrator was sent for a beat, as AI Dungeon's View Context shows it: its instructions, if they had room, and
 * the text it carries on from, with their [tokens] as counted against the story's [budget].
 */
public data class SentContext(val instructions: String?, val text: String, val tokens: Int, val budget: Int)

/**
 * One narrator writes the whole beat in one call, from what [AssembleContext] sends alone, asked for no more than the
 * story's length. The story's context is what it is sent, cut to what the model holds beside its answer.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteBeat(private val generator: TextGenerator, private val assemble: AssembleContext) : WriteBeat {

    override fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> = flow {
        emitAll(generator.writing(call(story, ask, model).request))
    }

    override fun context(story: Story, ask: BeatAsk, model: DraftingModel): SentContext {
        val (request, budget) = call(story, ask, model)
        val instructions = request.messages.filterIsInstance<ChatMessage.System>().singleOrNull()?.text
        val text = request.messages.filterIsInstance<ChatMessage.User>().joinToString("\n\n") { it.text }
        val tokens = listOfNotNull(instructions, text).sumOf(ContextRules::tokens)
        return SentContext(instructions, text, tokens, budget)
    }

    /** The request for the beat, with the budget it was assembled within. */
    private fun call(story: Story, ask: BeatAsk, model: DraftingModel): Call {
        val upTo = when (ask) {
            is BeatAsk.Next -> story.beats.size
            is BeatAsk.Again -> {
                require(story.beats.last().kind == Beat.Kind.Narration) { "Only a beat a model wrote is written again" }
                story.beats.size - 1
            }
        }
        val reply = ReplyLength.tokens(story.style.length)
        val limit = ReplyLimit.of(model, reply)
        val tuning = limit.tuning
        val held = model.model.contextLength?.let { it - (tuning.maxTokens ?: reply) }
        val budget = (held?.let { minOf(story.style.context, it) } ?: story.style.context).coerceAtLeast(0)
        val words = (limit as? ReplyLimit.Asked)?.let { ReplyLength.words(story.style.length) }
        val request = TextRequest(
            model = model.model,
            messages = assemble(story, upTo, ask, budget, words),
            tuning = tuning,
            sessionId = story.id.value,
        )
        return Call(request, budget)
    }

    private data class Call(val request: TextRequest, val budget: Int)
}

/** How long a beat of each length is: the tokens a model is asked for at most, and about as many words. */
internal object ReplyLength {
    fun tokens(length: StoryStyle.Length): Int = when (length) {
        StoryStyle.Length.Short -> ContextRules.SHORT_REPLY
        StoryStyle.Length.Medium -> ContextRules.MEDIUM_REPLY
        StoryStyle.Length.Long -> ContextRules.LONG_REPLY
    }

    fun words(length: StoryStyle.Length): Int = tokens(length) * ContextRules.WORDS_PER_HUNDRED_TOKENS / PERCENT

    private const val PERCENT = 100
}

/** How a beat is kept to its length: by the answer's cap, or, where reasoning shares that cap, by asking. */
private sealed interface ReplyLimit {
    val tuning: Tuning

    /** The cap holds the length: the answer is cut at it, as AI Dungeon cuts it. */
    data class Capped(override val tuning: Tuning) : ReplyLimit

    /**
     * The model thinks before it answers, at an effort and not a budget, so a cap would be spent thinking and could
     * leave nothing for the beat. The player's tuning goes as it is, and the length is asked for in words.
     */
    data class Asked(override val tuning: Tuning) : ReplyLimit

    companion object {
        fun of(model: DraftingModel, reply: Int): ReplyLimit {
            val tuning = model.tuning
            val support = model.model.reasoning
            return when (val reasoning = tuning.reasoning) {
                is Reasoning.Budget -> Capped(tuning.capped(reply + reasoning.maxTokens))
                is Reasoning.On -> Asked(tuning)
                Reasoning.Off -> Capped(tuning.capped(reply))
                null -> if (support != null && (support.mandatory || support.enabledByDefault)) {
                    Asked(tuning)
                } else {
                    Capped(tuning.capped(reply))
                }
            }
        }

        /** Capped at [tokens], or at the player's own lower cap. */
        private fun Tuning.capped(tokens: Int): Tuning = copy(maxTokens = minOf(maxTokens ?: tokens, tokens))
    }
}
