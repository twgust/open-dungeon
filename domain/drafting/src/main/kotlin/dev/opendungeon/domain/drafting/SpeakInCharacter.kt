package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.Perspective
import dev.opendungeon.domain.generation.TextEvent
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
)

/** Writes what one person says and does when the narration leaves it to them. */
public interface SpeakInCharacter {
    /**
     * A cold flow, like [WriteBeat]'s: nothing is requested until it is collected. It ends with exactly one
     * [WritingProgress.Written] or [WritingProgress.Failed], and every text it reports is their part so far, as
     * prose that fits into the beat, never longer than [MAX_LINE] characters.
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
        val request = TextRequest(
            model = model.model,
            messages = VoicePrompt.messages(cue),
            tuning = model.tuning,
            sessionId = story.value,
        )
        val written = StringBuilder()
        var shown = ""
        generator.stream(request).collect { event ->
            when (event) {
                is TextEvent.Delta -> {
                    written.append(event.text)
                    val line = VoicePrompt.cleaned(written.toString())
                    if (line.isNotEmpty() && line != shown) {
                        shown = line
                        emit(WritingProgress.Writing(line))
                    }
                }
                is TextEvent.Reasoning -> Unit
                is TextEvent.Completed -> {
                    val line = VoicePrompt.cleaned(written.toString())
                    emit(
                        if (line.isEmpty()) {
                            WritingProgress.Failed(
                                DraftingError.Unusable,
                            )
                        } else {
                            WritingProgress.Written(line, event.usage?.cost)
                        },
                    )
                }
                is TextEvent.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
            }
        }
    }
}
