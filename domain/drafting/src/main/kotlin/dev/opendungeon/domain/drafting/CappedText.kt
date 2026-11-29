package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import kotlinx.coroutines.flow.takeWhile
import java.math.BigDecimal

/** How a stream of text kept to a length ended. */
internal sealed interface CappedText {
    /** The text, cut back to its last whole sentence within the length when it ran past it or was cut off. */
    data class Done(val text: String, val cost: BigDecimal?) : CappedText

    data class Failed(val error: GenerationError) : CappedText
}

/**
 * Streams [request] as [clean] reads it, reporting each new text to [onText] until it runs past [chars], after which
 * nothing more is reported. A request [bounded] by a ceiling soon ends by itself, so it is read to its end for what it
 * cost; one that is not is cancelled there. A failure past the length loses nothing that is kept, so the text stands.
 * `null` when the stream ended without saying it was done.
 */
internal suspend fun TextGenerator.streamCapped(
    request: TextRequest,
    chars: Int,
    bounded: Boolean,
    clean: (String) -> String,
    onText: suspend (String) -> Unit,
): CappedText? {
    val reading = CappedReading(chars, clean)
    stream(request).takeWhile { !reading.full || bounded }.collect { event ->
        when (event) {
            is TextEvent.Delta -> reading.add(event.text)?.let { onText(it) }
            is TextEvent.Reasoning -> Unit
            is TextEvent.Completed -> reading.complete(event)
            is TextEvent.Failed -> reading.fail(event.error)
        }
    }
    return reading.result()
}

/** One capped stream as it is read. */
private class CappedReading(private val chars: Int, private val clean: (String) -> String) {
    private val written = StringBuilder()
    private var shown = ""
    private var cutOff = false
    private var completed = false
    private var cost: BigDecimal? = null
    private var failure: GenerationError? = null

    /** Whether the text has run past the length. */
    var full: Boolean = false
        private set

    /** The text with [delta], when it is news worth showing: whitespace and a lone quote arrive now and then. */
    fun add(delta: String): String? {
        written.append(delta)
        val text = clean(written.toString())
        full = full || text.length > chars
        if (full || text.isEmpty() || text == shown) return null
        shown = text
        return text
    }

    fun complete(event: TextEvent.Completed) {
        completed = true
        cutOff = event.cutOff
        cost = event.usage?.cost
    }

    fun fail(error: GenerationError) {
        if (!full) failure = error
    }

    fun result(): CappedText? {
        failure?.let { return CappedText.Failed(it) }
        if (!completed && !full) return null
        val text = clean(written.toString())
        val kept = if (full || cutOff) Sentences.within(text, chars) ?: text.take(chars).trimEnd() else text
        return CappedText.Done(kept, cost)
    }
}
