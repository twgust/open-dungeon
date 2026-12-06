package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.WordWindow
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.drafting.writing
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Story
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** Writes one move of a turn told by the cast, streaming as it writes. */
public interface WriteMove {
    /**
     * A cold flow, as [dev.opendungeon.domain.drafting.WriteBeat]'s: [cue]'s move after [story]'s first [upTo] beats,
     * ending with exactly one [WritingProgress.Written] or [WritingProgress.Failed].
     */
    public operator fun invoke(
        story: Story,
        upTo: Int,
        cue: Cue,
        ask: BeatAsk,
        model: DraftingModel,
    ): Flow<WritingProgress>

    /** The request [invoke] sends for the same arguments. */
    public fun request(story: Story, upTo: Int, cue: Cue, ask: BeatAsk, model: DraftingModel): TextRequest
}

/**
 * A move is written fast and short: reasoning off wherever the model lets it be, a token cap only then, since a
 * reasoning model would spend it thinking, and the move ended as it streams once it runs past its length. A line is
 * kept as the words said, in one pair of quotes, whatever the model put around them.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteMove(private val generator: TextGenerator) : WriteMove {

    override fun invoke(story: Story, upTo: Int, cue: Cue, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> =
        flow {
            val request = request(story, upTo, cue, ask, model)
            val written = generator.writing(request, window(cue.act))
            emitAll(if (cue.act == Act.Say) written.map(::asLine) else written)
        }

    override fun request(story: Story, upTo: Int, cue: Cue, ask: BeatAsk, model: DraftingModel): TextRequest =
        TextRequest(
            model = model.model,
            messages = EnsemblePrompts.messages(story, upTo, cue, ask),
            tuning = quick(model, cue.act),
            sessionId = story.id.value,
        )

    /** The player's tuning, with reasoning off where it can be, else at its lightest, and capped while it is off. */
    private fun quick(model: DraftingModel, act: Act): Tuning {
        val support = model.model.reasoning
        val reasoning = when {
            support == null -> model.tuning.reasoning
            !support.mandatory -> Reasoning.Off
            else -> support.supportedEfforts.lastOrNull()?.let { Reasoning.On(it) } ?: model.tuning.reasoning
        }
        val thinks = support != null && reasoning != Reasoning.Off
        return model.tuning.copy(reasoning = reasoning, maxTokens = if (thinks) null else tokens(act))
    }

    /**
     * A move running past its most words ends on its last whole sentence: the next move is written from it, and a
     * move left mid-motion is one the next writer finishes instead of writing its own.
     */
    private fun window(act: Act): WordWindow = when (act) {
        Act.Say -> WordWindow(1, EnsembleRules.SAY_MAX_WORDS)
        Act.Do -> WordWindow(1, EnsembleRules.DO_MAX_WORDS)
        else -> WordWindow(1, EnsembleRules.OUTCOME_MAX_WORDS)
    }

    private fun tokens(act: Act): Int = when (act) {
        Act.Say -> EnsembleRules.SAY_TOKENS
        Act.Do -> EnsembleRules.DO_TOKENS
        else -> EnsembleRules.OUTCOME_TOKENS
    }

    private fun asLine(progress: WritingProgress): WritingProgress = when (progress) {
        is WritingProgress.Writing -> WritingProgress.Writing(spoken(progress.text))
        is WritingProgress.Written -> progress.copy(text = spoken(progress.text))
        is WritingProgress.Failed -> progress
    }

    private companion object {
        /** How far into a line a lead-in such as `Skippa says:` may run before its quote opens. */
        const val LEAD_IN = 40

        /** The words said, in one pair of quotes: a lead-in before the opening quote is dropped. */
        fun spoken(text: String): String {
            val open = text.indexOfFirst { it == '"' || it == '“' }
            val words = if (open in 1..LEAD_IN) text.substring(open) else text
            return EnsembleText.quoted(words)
        }
    }
}
