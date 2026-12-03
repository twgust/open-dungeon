package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.StoryDraft
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Which naming tradition a story's people are named in. A setting is the player's own words, such as "a
 * sauna" or "a salt-war border town", so a model reads it rather than a list of keywords.
 */
public interface ResolveNameTradition {
    /**
     * The tradition [draft]'s people are named in, as [model] reads the story. A draft whose story has not
     * changed since it was last asked about gets the same tradition again without a request. An answer that
     * names no tradition reads as [NameTraditions.open]. Fails with [DraftingError.Generation] when the
     * request fails.
     */
    public suspend operator fun invoke(draft: StoryDraft, model: DraftingModel): Outcome<NameTradition, DraftingError>
}

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class DefaultResolveNameTradition(
    private val generator: StructuredGenerator,
    private val traditions: NameTraditions,
    sentences: SentenceBuilder,
) : ResolveNameTradition {

    private val brief = StoryBrief(sentences)
    private val prompt by lazy { TraditionPrompt(traditions.all) }

    /** The tradition each story was last given, by its brief, so casting and renaming agree on one. */
    private val resolved = object : LinkedHashMap<String, NameTradition>(REMEMBERED, LOAD, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, NameTradition>): Boolean =
            size > REMEMBERED
    }

    override suspend fun invoke(draft: StoryDraft, model: DraftingModel): Outcome<NameTradition, DraftingError> {
        val story = brief.of(draft, withPremise = true)
        synchronized(resolved) { resolved[story] }?.let { return Outcome.Success(it) }
        val request = StructuredRequest(
            model = model.model,
            messages = prompt.messages(story),
            serializer = TraditionPayload.serializer(),
            descriptions = prompt.descriptions,
            examples = listOf(TraditionPayload.EXAMPLE),
            tuning = model.tuning,
            sessionId = draft.id.value,
        )
        val tradition = when (val answer = generator.generate(request)) {
            is Outcome.Failure -> return Outcome.Failure(DraftingError.Generation(answer.error))
            is Outcome.Success -> traditions.byId(answer.value.tradition.trim().lowercase()) ?: traditions.open
        }
        synchronized(resolved) { resolved[story] = tradition }
        return Outcome.Success(tradition)
    }

    private companion object {
        const val REMEMBERED = 32
        const val LOAD = 0.75f
    }
}

/** The instructions and the ask for a story's naming tradition. */
internal class TraditionPrompt(private val traditions: List<NameTradition>) {

    val descriptions: Map<String, String> = mapOf(
        "Tradition.tradition" to "The id of one tradition from the list: ${traditions.joinToString { it.id }}",
    )

    fun messages(story: String): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
        ChatMessage.User(
            buildString {
                append(story)
                append("\n\nNaming traditions:")
                traditions.forEach { append("\n- ${it.id}: ${it.describes}") }
                append("\n\nWhich tradition are this story's people named in?")
            },
        ),
    )

    private companion object {
        val SYSTEM =
            """
            You choose how the people of an interactive story are named, from a fixed list of naming traditions.
            Choose the tradition their families would have named them in: the place and era the setting implies, not the mood of the genre.
            A story set in the present day or the near future that implies no other place is named in the present-day English tradition.
            A story set in the past of a real place is named in that place's tradition of the time.
            An invented world of swords and old magic is named in whichever medieval tradition sounds most like it.
            Choose the open tradition only when none of the others fits.
            """.trimIndent()
    }
}

/** What the model answers. */
@Serializable
@SerialName("Tradition")
internal data class TraditionPayload(val tradition: String) {
    companion object {
        val EXAMPLE = TraditionPayload("english")
    }
}
