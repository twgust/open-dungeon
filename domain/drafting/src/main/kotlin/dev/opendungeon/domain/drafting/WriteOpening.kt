package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.StoryDraft
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** Writes how a story begins from its four parts, streaming as it writes. */
public interface WriteOpening {
    /**
     * A cold flow: nothing is requested until it is collected, and cancelling the collector cancels the
     * request. It ends with exactly one [WritingProgress.Written] or [WritingProgress.Failed]; every text it reports
     * is the opening so far, whole.
     */
    public operator fun invoke(draft: StoryDraft, model: DraftingModel): Flow<WritingProgress>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteOpening(private val generator: TextGenerator, guide: NamingGuide) : WriteOpening {

    private val prompt = OpeningPrompt(guide)

    override fun invoke(draft: StoryDraft, model: DraftingModel): Flow<WritingProgress> = flow {
        val request = TextRequest(
            model = model.model,
            messages = prompt.messages(draft),
            tuning = model.tuning,
            sessionId = draft.id.value,
        )
        emitAll(generator.writing(request))
    }
}

/**
 * The instructions and the ask for an opening: the narrator's, as the player wrote them, over everything the player
 * set up. The opening is the narrator's first beat, so the same instructions write it as every beat after.
 */
internal class OpeningPrompt(private val guide: NamingGuide) {

    fun messages(draft: StoryDraft): List<ChatMessage> = listOf(
        ChatMessage.System(Narrator.instructions(draft.instructions)),
        ChatMessage.User(
            buildString {
                append(StoryBrief.of(draft))
                append("\n\n")
                append(guide.notes(draft, heading = NEWCOMERS))
                draft.authorsNote.takeIf(String::isNotEmpty)?.let { append("\n\n").append(NOTE).append(it) }
                append("\n\n").append(FRESH)
            },
        ),
    )

    companion object {
        const val NEWCOMERS = "Names, for anyone new who needs one:"
        const val NOTE = "The author's note, for every beat, not part of the story: "
        const val FRESH =
            "Write how the story begins, in two or three short paragraphs. \"You\" says and does nothing yet beyond " +
                "being where the story starts: stop at a moment the player can answer."
    }
}
