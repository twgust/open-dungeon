package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach

/** A writer's requests and what came back, kept in [calls], around the real [generator]. */
internal class Recording(private val generator: TextGenerator, private val calls: MutableList<BeatCall>) :
    TextGenerator {
    override fun stream(request: TextRequest): Flow<TextEvent> {
        val answer = StringBuilder()
        return generator.stream(request).onEach { event ->
            when (event) {
                is TextEvent.Delta -> answer.append(event.text)
                is TextEvent.Completed ->
                    calls += BeatCall.of(request.messages, answer.toString(), event.usage?.cost?.toPlainString())
                is TextEvent.Failed -> calls += BeatCall.of(request.messages, "(failed: ${event.error})", null)
                is TextEvent.Reasoning -> Unit
            }
        }
    }
}
