package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Story text as [request] writes it, streaming: exactly what the model wrote, with only the whitespace around it
 * trimmed. Nothing is rewritten, cut or laid out again, so what the player reads is what the prompt led to.
 *
 * A cold flow that ends with exactly one [WritingProgress.Written] or [WritingProgress.Failed]. A model that wrote
 * nothing but whitespace wrote nothing usable.
 */
internal fun TextGenerator.writing(request: TextRequest): Flow<WritingProgress> = flow {
    val written = StringBuilder()
    var shown = ""
    stream(request).collect { event ->
        when (event) {
            is TextEvent.Delta -> {
                written.append(event.text)
                val text = written.trim().toString()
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
                    if (text.isEmpty()) {
                        WritingProgress.Failed(DraftingError.Unusable)
                    } else {
                        WritingProgress.Written(text, event.usage?.cost)
                    },
                )
            }
            is TextEvent.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
        }
    }
}
