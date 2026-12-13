package dev.opendungeon.domain.drafting.author

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.WordWindow
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.drafting.ensemble.Chance
import dev.opendungeon.domain.drafting.writing
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Story
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.KSerializer

/** Writes a beat of a story told by its author: planned first, then narrated, streaming as it is narrated. */
public interface WriteAuthored {
    /**
     * A cold flow, as [dev.opendungeon.domain.drafting.WriteBeat]'s: the beat after [story]'s first [upTo] beats, as
     * [ask] asks for it, ending with exactly one [WritingProgress.Written] or [WritingProgress.Failed]. Nothing streams
     * while the beat is planned; the narration streams once it starts.
     */
    public operator fun invoke(story: Story, upTo: Int, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress>

    /**
     * The first request [invoke] sends for the same arguments: the reader's, which reads the most of the story. What
     * the narrator is sent depends on the plan, and is not known until the beat is planned.
     */
    public fun request(story: Story, upTo: Int, ask: BeatAsk, model: DraftingModel): List<ChatMessage>
}

/**
 * An authored beat is decided before it is written, each decision by the step suited to it:
 *
 * 1. The reader lays out the situation: where "you" are and what reaches "you" there, everyone who matters with what
 *    they want and know, the open threads, what was set up and has not mattered yet, and the developments most stories
 *    would bring next. Thinking, where the model can.
 * 2. Chance draws [AuthorRules.SEEDS] established things from the situation, dormant ones likelier, and the author
 *    imagines from each, in parallel, ideas a reader would not see coming that trace back to what is established. Not
 *    thinking: thinking makes choices safer, and the ideas are where the story must not play safe.
 * 3. The editor judges every idea: grounded, in character, leaving "you" free, how surprising, how clear in hindsight.
 *    Thinking, where the model can: judging is checking.
 * 4. Chance picks the idea told among those that pass, the best likeliest, by [Choose].
 * 5. The narrator writes it in the story's voice, from the plan and the latest story only, streaming, ended within the
 *    story's length as any beat is.
 *
 * Any planning request failing fails the beat with [DraftingError.Generation], as a narrator's failing does; ideas from
 * the seeds whose requests succeeded are enough to go on with.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteAuthored(
    private val text: TextGenerator,
    private val structured: StructuredGenerator,
    private val chance: Chance,
) : WriteAuthored {

    override fun invoke(story: Story, upTo: Int, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> = flow {
        when (val planned = plan(story, upTo, ask, model)) {
            is Outcome.Failure -> emit(WritingProgress.Failed(DraftingError.Generation(planned.error)))
            is Outcome.Success -> {
                val request = TextRequest(
                    model = model.model,
                    messages = AuthorPrompts.tell(story, upTo, planned.value),
                    tuning = model.tuning,
                    sessionId = story.id.value,
                )
                emitAll(text.writing(request, WordWindow.of(story.style.length)))
            }
        }
    }

    override fun request(story: Story, upTo: Int, ask: BeatAsk, model: DraftingModel): List<ChatMessage> =
        AuthorPrompts.read(story, upTo, ask)

    /** The idea the beat tells. */
    private suspend fun plan(
        story: Story,
        upTo: Int,
        ask: BeatAsk,
        model: DraftingModel,
    ): Outcome<IdeaPayload, GenerationError> {
        val situation = ask(
            story,
            model,
            considered(model),
            AuthorPrompts.read(story, upTo, ask),
            SituationPayload.serializer(),
            SituationPayload.DESCRIPTIONS,
            SituationPayload.EXAMPLE,
        ).valueOr { return Outcome.Failure(it) }
        val ideas = imagine(story, upTo, ask, model, situation).valueOr { return Outcome.Failure(it) }
        val verdicts = ask(
            story,
            model,
            considered(model),
            AuthorPrompts.judge(story, upTo, ask, situation, ideas),
            VerdictsPayload.serializer(),
            VerdictsPayload.DESCRIPTIONS,
            VerdictsPayload.EXAMPLE,
        ).valueOr { return Outcome.Failure(it) }
        return Outcome.Success(Choose.of(ideas, verdicts.verdicts, chance))
    }

    /**
     * Every idea the seeds drawn from [situation] grow, a request per seed at once; one request with no seed when the
     * situation holds nothing to grow from. Fails only when no request gave an idea.
     */
    private suspend fun imagine(
        story: Story,
        upTo: Int,
        ask: BeatAsk,
        model: DraftingModel,
        situation: SituationPayload,
    ): Outcome<List<IdeaPayload>, GenerationError> {
        val seeds: List<Seed?> = Seeds.draw(situation, chance).ifEmpty { listOf(null) }
        val answers = coroutineScope {
            seeds.map { seed ->
                async {
                    ask(
                        story,
                        model,
                        quick(model),
                        AuthorPrompts.imagine(story, upTo, ask, situation, seed),
                        IdeasPayload.serializer(),
                        IdeasPayload.DESCRIPTIONS,
                        IdeasPayload.EXAMPLE,
                    )
                }
            }.awaitAll()
        }
        val ideas = answers.filterIsInstance<Outcome.Success<IdeasPayload>>().flatMap { it.value.ideas }
        return when {
            ideas.isNotEmpty() -> Outcome.Success(ideas)
            else -> Outcome.Failure(answers.filterIsInstance<Outcome.Failure<GenerationError>>().first().error)
        }
    }

    @Suppress("LongParameterList") // One structured request, whole.
    private suspend fun <T> ask(
        story: Story,
        model: DraftingModel,
        tuning: Tuning,
        messages: List<ChatMessage>,
        serializer: KSerializer<T>,
        descriptions: Map<String, String>,
        example: T,
    ): Outcome<T, GenerationError> = structured.generate(
        StructuredRequest(
            model = model.model,
            messages = messages,
            serializer = serializer,
            descriptions = descriptions,
            examples = listOf(example),
            tuning = tuning,
            sessionId = story.id.value,
        ),
    )

    private inline fun <T> Outcome<T, GenerationError>.valueOr(failed: (GenerationError) -> Nothing): T = when (this) {
        is Outcome.Success -> value
        is Outcome.Failure -> failed(error)
    }

    private companion object {
        /**
         * The player's tuning, thinking hard where the model can: at [AuthorRules.CONSIDERED_EFFORT] when it offers
         * that, else its own default effort. Never capped, as a cap would be spent thinking.
         */
        fun considered(model: DraftingModel): Tuning {
            val support = model.model.reasoning ?: return model.tuning.copy(maxTokens = null)
            val effort = support.supportedEfforts.firstOrNull { it.wireName == AuthorRules.CONSIDERED_EFFORT }
                ?: support.defaultEffort
            return model.tuning.copy(reasoning = Reasoning.On(effort), maxTokens = null)
        }

        /** The player's tuning, with reasoning off where it can be, else at its lightest. */
        fun quick(model: DraftingModel): Tuning {
            val support = model.model.reasoning ?: return model.tuning.copy(maxTokens = null)
            val reasoning = when {
                !support.mandatory -> Reasoning.Off
                else -> support.supportedEfforts.lastOrNull()?.let { Reasoning.On(it) } ?: model.tuning.reasoning
            }
            return model.tuning.copy(reasoning = reasoning, maxTokens = null)
        }
    }
}
