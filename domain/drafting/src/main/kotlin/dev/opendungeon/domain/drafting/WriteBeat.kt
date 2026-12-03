package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Tuning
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
}

/**
 * One narrator writes the whole beat in one call, from what [AssembleContext] sends alone, asked for no more than the
 * story's length. The story's context is what it is sent, cut to what the model holds beside its answer.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteBeat(private val generator: TextGenerator, private val assemble: AssembleContext) : WriteBeat {

    override fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> = flow {
        val upTo = when (ask) {
            is BeatAsk.Next -> story.beats.size
            is BeatAsk.Again -> {
                require(story.beats.last().kind == Beat.Kind.Narration) { "Only a beat a model wrote is written again" }
                story.beats.size - 1
            }
        }
        val tuning = model.tuning.forReply(
            ReplyLength.tokens(story.style.length),
            mayReason =
                model.model.reasoning != null,
        )
        val answer = tuning.maxTokens ?: ReplyLength.tokens(story.style.length)
        val held = model.model.contextLength?.let { it - answer }
        val budget = (held?.let { minOf(story.style.context, it) } ?: story.style.context).coerceAtLeast(0)
        val request = TextRequest(
            model = model.model,
            messages = assemble(story, upTo, ask, budget),
            tuning = tuning,
            sessionId = story.id.value,
        )
        emitAll(generator.writing(request))
    }
}

/** How many tokens a beat of each length asks a model for, at most. */
internal object ReplyLength {
    fun tokens(length: StoryStyle.Length): Int = when (length) {
        StoryStyle.Length.Short -> ContextRules.SHORT_REPLY
        StoryStyle.Length.Medium -> ContextRules.MEDIUM_REPLY
        StoryStyle.Length.Long -> ContextRules.LONG_REPLY
    }
}

/**
 * This tuning with its answer capped at [tokens], or at the player's own lower cap. A model that may reason keeps the
 * player's tuning as it is: its reasoning shares the cap, and could leave nothing for the beat.
 */
private fun Tuning.forReply(tokens: Int, mayReason: Boolean): Tuning =
    if (mayReason) this else copy(maxTokens = minOf(maxTokens ?: tokens, tokens))
