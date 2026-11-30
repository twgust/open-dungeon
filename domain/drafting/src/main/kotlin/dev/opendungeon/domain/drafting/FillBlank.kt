package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Writes more words for one blank of a seed, once the player has seen every word it came with. */
public interface FillBlank {
    /**
     * [seed] with new unused words in its blank [key], each a new idea rather than a rewording of a word the
     * blank already has, or [DraftingError.Unusable] when the model wrote nothing new that fits.
     */
    public suspend operator fun invoke(seed: Seed, key: String, model: DraftingModel): Outcome<Seed, DraftingError>
}

/**
 * Asks for more fills than it keeps, each from a different angle the model names first, and keeps those
 * [FillSimilarity] finds new. Naming the angle makes the model spread out before it writes; the check
 * catches what drifts back anyway.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultFillBlank(private val generator: StructuredGenerator, private val similarity: FillSimilarity) :
    FillBlank {

    override suspend fun invoke(seed: Seed, key: String, model: DraftingModel): Outcome<Seed, DraftingError> {
        val blank = requireNotNull(seed.blank(key)) { "The seed has no blank called $key" }
        val request = StructuredRequest(
            model = model.model,
            messages = FillsPrompt.messages(seed, blank),
            serializer = FillsPayload.serializer(),
            descriptions = FillsPayload.DESCRIPTIONS,
            examples = listOf(FillsPayload.EXAMPLE),
            tuning = model.tuning,
        )
        val written = when (val answer = generator.generate(request)) {
            is Outcome.Failure -> return Outcome.Failure(DraftingError.Generation(answer.error))
            is Outcome.Success -> answer.value.fills.map { it.fill }.filter(String::isNotBlank)
        }
        val fresh = similarity.distinct(written, offered = blank.shown + blank.unused)
        val more = blank.withMore(fresh, limit = FillsPrompt.KEPT)
        return if (more.unused.size == blank.unused.size) {
            Outcome.Failure(DraftingError.Unusable)
        } else {
            Outcome.Success(seed.with(more))
        }
    }
}

/** The instructions and the ask for more words in one blank. */
internal object FillsPrompt {

    /** How many fills are asked for: more than are kept, as some come back too like the words offered. */
    const val ASKED: Int = 8

    /** How many new fills a blank takes at most from one ask. */
    const val KEPT: Int = 6

    /**
     * Every word the blank has is listed as taken, not only the one in it now: shown a single word, a model
     * writes that word over and over in new clothes.
     */
    fun messages(seed: Seed, blank: Seed.Blank): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
        ChatMessage.User(
            buildString {
                append("Genre: ${seed.genre}, told ${seed.tone}.")
                append("\nSentence: ${seed.template}")
                seed.blanks.filter { it.key != blank.key }.forEach { append("\n{${it.key}} is now: ${it.fill}") }
                append("\n\nAlready offered for {${blank.key}}, so leave these ideas alone:")
                (blank.shown + blank.unused).forEach { append("\n- $it") }
                append("\n\nFill {${blank.key}}, which asks for ${blank.kind.word}.")
            },
        ),
    )

    private val SYSTEM =
        """
        You fill one blank in a one-line story premise. The player plays the main character, addressed as "you".
        Write $ASKED fills, each from a different angle. Name the angle first, in a few words, then write the fill. No two angles may be alike, and none may be the angle of a word already offered.
        A fill that rewords an offered one is wasted: no synonyms, no offered noun with a new word in front, no offered twist on a new noun. Go somewhere the offered words never went.
        Every fill reads well in the sentence and fits its genre and tone. Surprise the player.
        Keep each fill under 40 characters. Put any article the sentence needs inside the fill.
        """.trimIndent()
}

@Serializable
@SerialName("Fills")
internal data class FillsPayload(val fills: List<FillPayload>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Fills.fills" to "${FillsPrompt.ASKED} fills for the blank, each from a different angle",
            "Fill.angle" to "What sets this fill apart from the others and from every word offered, in a few words",
            "Fill.fill" to "The fill, as it reads in the sentence",
        )

        /** The shape of an answer, shown only to models that read the schema as instructions. */
        val EXAMPLE = FillsPayload(
            listOf(
                FillPayload("an animal, alive", "a live goose"),
                FillPayload("too much of something small", "forty pounds of glitter"),
                FillPayload("a machine out of place", "a decommissioned tank"),
                FillPayload("paperwork with teeth", "a forged will"),
                FillPayload("something that should not exist", "a jar of bottled thunder"),
                FillPayload("a crowd", "a coachload of nuns"),
                FillPayload("food gone wrong", "a wedding cake, half eaten"),
                FillPayload("an heirloom", "grandad's glass eye"),
            ),
        )
    }
}

@Serializable
@SerialName("Fill")
internal data class FillPayload(val angle: String, val fill: String)
