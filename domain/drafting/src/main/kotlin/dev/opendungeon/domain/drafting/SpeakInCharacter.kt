package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.Perspective
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Told
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** What one person in a beat is asked to answer: the beat so far, as they perceived it. */
public data class Cue(
    /** Whose turn it is, and everything they can draw on. Nothing else about the story reaches them. */
    val perspective: Perspective,
    /** The parts of the beat being written that they perceived, in order: their moment, up to now. */
    val moment: List<Told>,
    /** How the player wants the story written, for how much they say. */
    val style: StoryStyle,
    /**
     * The most of the beat their part may take, in tokens of what the player reads, when the beat has a ceiling; a part
     * that runs on is cut back to its last whole sentence that fits. `null` leaves it to [SpeakInCharacter.MAX_LINE].
     */
    val allowance: Int? = null,
) {
    init {
        require(allowance == null || allowance > 0) { "A part that may take nothing is not asked for, was $allowance" }
    }
}

/** Writes what one person says and does when the narration leaves it to them. */
public interface SpeakInCharacter {
    /**
     * A cold flow, like [WriteBeat]'s: nothing is requested until it is collected. It ends with exactly one
     * [WritingProgress.Written] or [WritingProgress.Failed], and every text it reports is their part so far, as
     * prose that fits into the beat, never longer than [MAX_LINE] characters. A part that runs past
     * [Cue.allowance] stops there and ends on its last whole sentence that fits.
     */
    public operator fun invoke(story: StoryId, cue: Cue, model: DraftingModel): Flow<WritingProgress>

    public companion object {
        /** A long speech, not a scene: the narration carries everything else. */
        public const val MAX_LINE: Int = 1_500
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultSpeakInCharacter(private val generator: TextGenerator) : SpeakInCharacter {

    override fun invoke(story: StoryId, cue: Cue, model: DraftingModel): Flow<WritingProgress> = flow {
        val allowance = cue.allowance
        val request = TextRequest(
            model = model.model,
            messages = VoicePrompt.messages(cue),
            tuning = if (allowance == null) model.tuning else BeatBudget.ceiling(model, allowance),
            sessionId = story.value,
        )
        val read = generator.streamCapped(
            request = request,
            chars = allowance?.let { minOf(it * BeatBudget.CHARS_PER_TOKEN, SpeakInCharacter.MAX_LINE) }
                ?: SpeakInCharacter.MAX_LINE,
            bounded = allowance == null || BeatBudget.isBounded(model),
            clean = VoicePrompt::cleaned,
            onText = { emit(WritingProgress.Writing(it)) },
        )
        when (read) {
            null -> Unit
            is CappedText.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(read.error)))
            is CappedText.Done -> emit(
                if (read.text.isEmpty()) {
                    WritingProgress.Failed(DraftingError.Unusable)
                } else {
                    WritingProgress.Written(read.text, read.cost)
                },
            )
        }
    }
}
