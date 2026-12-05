package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile

/**
 * Story text as [request] writes it, streaming: what the model wrote, with only the whitespace around it trimmed.
 * Nothing is rewritten or laid out again, so what the player reads is what the prompt led to; it is only ended:
 *
 * - once it runs past [window], at its best break within it, and the request is cancelled there: a safety net under
 *   the pacing the narrator is asked for, never a token cap, which a reasoning model spends thinking;
 * - where the model was stopped at a token limit, on its last whole sentence, never mid-sentence.
 *
 * A cold flow that ends with exactly one [WritingProgress.Written] or [WritingProgress.Failed]. A model that wrote
 * nothing but whitespace wrote nothing usable. A text ended at [window] carries no cost, as the request never
 * finished to report one.
 */
internal fun TextGenerator.writing(request: TextRequest, window: WordWindow? = null): Flow<WritingProgress> = flow {
    val written = StringBuilder()
    var shown = ""
    emitAll(
        stream(request).transformWhile { event ->
            when (event) {
                is TextEvent.Delta -> {
                    written.append(event.text)
                    val text = written.trim().toString()
                    if (window != null && BeatEnd.words(text) > window.max) {
                        emit(WritingProgress.Written(BeatEnd.within(text, window)))
                        return@transformWhile false
                    }
                    // Whitespace arrives on its own now and then; only text worth showing is reported.
                    if (text.isNotEmpty() && text != shown) {
                        shown = text
                        emit(WritingProgress.Writing(text))
                    }
                }
                is TextEvent.Reasoning -> Unit
                is TextEvent.Completed -> {
                    val text = written.trim().toString()
                    emit(
                        when {
                            text.isEmpty() -> WritingProgress.Failed(DraftingError.Unusable)
                            event.cutOff -> WritingProgress.Written(BeatEnd.afterCutOff(text), event.usage?.cost)
                            else -> WritingProgress.Written(text, event.usage?.cost)
                        },
                    )
                }
                is TextEvent.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
            }
            true
        },
    )
}
