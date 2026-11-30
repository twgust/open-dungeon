package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.Perspective
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Told
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import java.math.BigDecimal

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
    /**
     * The player's direction for the beat, never part of the story: what they asked for of it, or what they want
     * different in a beat written again. They follow it wherever it concerns them.
     */
    val direction: String? = null,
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
     * [Cue.allowance] stops there and ends on its last whole sentence that fits. A part may be written twice, when
     * the first claims what the person was never given; the texts then start over, and the second one stands.
     */
    public operator fun invoke(story: StoryId, cue: Cue, model: DraftingModel): Flow<WritingProgress>

    public companion object {
        /** A long speech, not a scene: the narration carries everything else. */
        public const val MAX_LINE: Int = 1_500
    }
}

/**
 * Writes each part from the person's [Cue], then has [check] read it against that cue. A part that fills in what the
 * story kept from them is written once more, told what it claimed; the second answer stands, checked or not, so a part
 * costs at most two writes and one check.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultSpeakInCharacter(private val generator: TextGenerator, private val check: CheckLine) :
    SpeakInCharacter {

    override fun invoke(story: StoryId, cue: Cue, model: DraftingModel): Flow<WritingProgress> = flow {
        val first = VoicePrompt.messages(cue)
        val read = write(story, cue, model, first) ?: return@flow
        val kept = when {
            read !is CappedText.Done || read.text.isEmpty() -> read
            else -> when (val checked = check(cue, read.text, model)) {
                LineCheck.Fine -> read
                is LineCheck.Overreaches -> {
                    val again = first + ChatMessage.Assistant(read.text) +
                        ChatMessage.User(VoicePrompt.again(cue, checked.claims))
                    when (val rewrite = write(story, cue, model, again)) {
                        null -> return@flow
                        is CappedText.Done -> if (rewrite.text.isEmpty()) read else rewrite.costing(read.cost)
                        // The first part was whole; a failed rewrite takes nothing from it.
                        is CappedText.Failed -> read
                    }
                }
            }
        }
        when (kept) {
            is CappedText.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(kept.error)))
            is CappedText.Done -> emit(
                if (kept.text.isEmpty()) {
                    WritingProgress.Failed(DraftingError.Unusable)
                } else {
                    WritingProgress.Written(kept.text, kept.cost)
                },
            )
        }
    }

    private suspend fun FlowCollector<WritingProgress>.write(
        story: StoryId,
        cue: Cue,
        model: DraftingModel,
        messages: List<ChatMessage>,
    ): CappedText? {
        val allowance = cue.allowance
        val request = TextRequest(
            model = model.model,
            messages = messages,
            tuning = if (allowance == null) model.tuning else BeatBudget.ceiling(model, allowance),
            sessionId = story.value,
        )
        return generator.streamCapped(
            request = request,
            chars = allowance?.let { minOf(it * BeatBudget.CHARS_PER_TOKEN, SpeakInCharacter.MAX_LINE) }
                ?: SpeakInCharacter.MAX_LINE,
            bounded = allowance == null || BeatBudget.isBounded(model),
            clean = VoicePrompt::cleaned,
            onText = { emit(WritingProgress.Writing(it)) },
        )
    }

    private fun CappedText.Done.costing(before: BigDecimal?): CappedText.Done =
        copy(cost = if (cost == null || before == null) cost ?: before else cost + before)
}
