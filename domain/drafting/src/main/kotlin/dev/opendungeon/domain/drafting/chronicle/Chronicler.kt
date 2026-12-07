package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** Writes a chronicle's lines with a model. How is its own affair: callers only hand it the story and get lines. */
public interface Chronicler {
    /**
     * The lines [part], one or more exchanges, adds to [story]'s chronicle, whose latest lines are [earlier], oldest
     * first: at most [most], and none when nothing in it turned the story. [marked] when the player asked for it, having
     * just seen something significant happen.
     */
    public suspend fun read(
        story: StoryId,
        setup: StorySetup,
        earlier: List<String>,
        part: List<Beat>,
        most: Int,
        marked: Boolean,
        model: AiModel,
    ): Outcome<List<String>, DraftingError>

    /** One line in place of [lines], a run of [story]'s chronicle whose lines before it are [earlier]. */
    public suspend fun fold(
        story: StoryId,
        setup: StorySetup,
        earlier: List<String>,
        lines: List<String>,
        model: AiModel,
    ): Outcome<String, DraftingError>
}

/**
 * Asks the story's own model, untuned: the player's tuning is for prose, and a summary wants the model's plainest
 * answer. The answer is read leniently, as models wrap lists in their own ways; one with nothing usable in it fails.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultChronicler(private val generator: TextGenerator) : Chronicler {

    override suspend fun read(
        story: StoryId,
        setup: StorySetup,
        earlier: List<String>,
        part: List<Beat>,
        most: Int,
        marked: Boolean,
        model: AiModel,
    ): Outcome<List<String>, DraftingError> =
        when (val answer = answer(story, model, ChroniclePrompt.read(setup, earlier, part, most, marked))) {
            is Outcome.Failure -> answer
            is Outcome.Success ->
                ChroniclePrompt.linesOf(answer.value, most)?.let { Outcome.Success(it) }
                    ?: Outcome.Failure(DraftingError.Unusable)
        }

    override suspend fun fold(
        story: StoryId,
        setup: StorySetup,
        earlier: List<String>,
        lines: List<String>,
        model: AiModel,
    ): Outcome<String, DraftingError> =
        when (val answer = answer(story, model, ChroniclePrompt.fold(setup, earlier, lines))) {
            is Outcome.Failure -> answer
            is Outcome.Success ->
                ChroniclePrompt.lineOf(answer.value)?.let { Outcome.Success(it) }
                    ?: Outcome.Failure(DraftingError.Unusable)
        }

    /** What the model answers to [messages], whole; reasoning is left out. */
    private suspend fun answer(
        story: StoryId,
        model: AiModel,
        messages: List<ChatMessage>,
    ): Outcome<String, DraftingError> {
        val request =
            TextRequest(model = model, messages = messages, tuning = Tuning.Untouched, sessionId = story.value)
        val written = StringBuilder()
        var failure: DraftingError? = null
        generator.stream(request).collect { event ->
            when (event) {
                is TextEvent.Delta -> written.append(event.text)
                is TextEvent.Failed -> failure = DraftingError.Generation(event.error)
                is TextEvent.Reasoning, is TextEvent.Completed -> Unit
            }
        }
        return failure?.let { Outcome.Failure(it) } ?: Outcome.Success(written.toString())
    }
}
