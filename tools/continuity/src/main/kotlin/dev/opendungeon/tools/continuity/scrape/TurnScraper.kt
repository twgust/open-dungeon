package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** Reads one turn, framed by [ScrapePrompts], and answers what it changed. */
internal interface TurnScraper {
    suspend fun read(messages: List<ChatMessage>, model: ModelChoice): Outcome<TurnReading, GenerationError>
}

/** A model as scraper, through the app's structured generation. */
@Inject
@ContributesBinding(AppScope::class)
internal class ModelTurnScraper(private val generator: StructuredGenerator) : TurnScraper {

    override suspend fun read(messages: List<ChatMessage>, model: ModelChoice): Outcome<TurnReading, GenerationError> =
        generator.generate(
            StructuredRequest(
                model = model.model,
                messages = messages,
                serializer = TurnReading.serializer(),
                descriptions = TurnReading.DESCRIPTIONS,
                examples = listOf(TurnReading.EXAMPLE),
                tuning = model.tuning,
            ),
        )
}
