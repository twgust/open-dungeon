package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.StoryDraft
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Casts a story that started from a seed: the player's character and the person they meet first, from
 * whatever the player said about either, inventing the rest.
 */
public interface CastSeed {
    /**
     * The two people of [draft], whose premise is the seed's sentence. [you] and [them] are the player's
     * own words about each, or `null` to leave them to the model; [counterpart] is how the sentence names
     * the other person, such as "your grandmother".
     *
     * The player's character has no secret; the other person has a [Secret.Sealed] one. Both are named
     * from the story's naming tradition, unless the player wrote the name themselves: see [PrepareNaming]
     * and [FitNames]. Fails with [DraftingError.Unusable] when the model left either without a name, or
     * with one that could not be made to fit.
     */
    public suspend operator fun invoke(
        draft: StoryDraft,
        counterpart: String,
        you: String?,
        them: String?,
        model: DraftingModel,
    ): Outcome<SeedCast, DraftingError>
}

/** The people a seeded story starts with. */
public data class SeedCast(val you: Character, val them: Character)

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCastSeed(
    private val generator: StructuredGenerator,
    private val ids: IdGenerator,
    private val prepareNaming: PrepareNaming,
    private val fitNames: FitNames,
    guide: NamingGuide,
    sentences: SentenceBuilder,
) : CastSeed {

    private val prompt = SeedCastPrompt(StoryBrief(sentences), NamingNotes(guide))

    override suspend fun invoke(
        draft: StoryDraft,
        counterpart: String,
        you: String?,
        them: String?,
        model: DraftingModel,
    ): Outcome<SeedCast, DraftingError> {
        val aboutYou = you?.takeIf(String::isNotBlank)
        val aboutThem = them?.takeIf(String::isNotBlank)
        val naming = when (val prepared = prepareNaming(draft, model)) {
            is Outcome.Failure -> return prepared
            is Outcome.Success -> prepared.value
        }
        val request = StructuredRequest(
            model = model.model,
            messages = prompt.messages(draft, naming, counterpart, aboutYou, aboutThem),
            serializer = SeedCastPayload.serializer(),
            descriptions = SeedCastPayload.DESCRIPTIONS,
            examples = listOf(SeedCastPayload.EXAMPLE),
            tuning = model.tuning,
            sessionId = draft.id.value,
        )
        val payload = when (val answer = generator.generate(request)) {
            is Outcome.Failure -> return Outcome.Failure(DraftingError.Generation(answer.error))
            is Outcome.Success -> answer.value
        }
        val player = payload.you.toCharacter(secret = false) ?: return Outcome.Failure(DraftingError.Unusable)
        val other = payload.them.toCharacter(secret = true) ?: return Outcome.Failure(DraftingError.Unusable)
        val playerWords = listOfNotNull(aboutYou, aboutThem)
        return when (val named = fitNames(listOf(player, other), draft, naming, model, playerWords)) {
            is Outcome.Failure -> named
            is Outcome.Success -> Outcome.Success(SeedCast(you = named.value.first(), them = named.value.last()))
        }
    }

    /** Someone without a name cannot be put in a sentence, so the answer is not used. */
    private fun PersonPayload.toCharacter(secret: Boolean): Character? = toCharacter(
        id = CharacterId(ids.next()),
        // The player's own card never has a secret, whatever the model wrote there.
        secret = this.secret.clean()?.takeIf { secret }?.let(Secret::Sealed) ?: Secret.None,
    )
}

/** The instructions and the ask for a seeded story's two people. */
internal class SeedCastPrompt(private val brief: StoryBrief, private val notes: NamingNotes) {

    fun messages(
        draft: StoryDraft,
        naming: Naming,
        counterpart: String,
        you: String?,
        them: String?,
    ): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
        ChatMessage.User(
            buildString {
                append(brief.of(draft, withPremise = true))
                append("\n\n")
                append(notes.of(draft, naming))
                append("\n\nYou, the player's character: ")
                append(you?.let { "the player says \"$it\"" } ?: INVENT)
                append("\nThem, $counterpart: ")
                append(them?.let { "the player says \"$it\"" } ?: INVENT)
                append("\n\nCast you and them.")
            },
        ),
    )

    private companion object {
        const val INVENT = "invent them to fit the premise"

        val SYSTEM =
            """
            You cast the two people an interactive story starts with: the player's character, addressed as "you", and the person the premise names, "them".
            Where the player describes a person, keep everything they said and fill in the rest so it fits. Where they do not, invent someone who fits the premise.
            Nobody has to be human: either may be a starship's mind, a galactic emperor or a talking cat, whatever this story's world holds.
            Give both a name that fits the story's world, their properties under labels that fit them (always their age, in whatever terms fit what they are), something concrete they want, a habit and what sets it off, and two lines they would say.
            Give them a secret that would change the story if it came out; it is never shown to the player. The player's character has no secret: leave it empty.
            Keep every field to a phrase or one short sentence.
            """.trimIndent()
    }
}

/** What the model answers. Every field is required, so the schema stays valid for strict structured outputs. */
@Serializable
@SerialName("SeedCast")
internal data class SeedCastPayload(val you: PersonPayload, val them: PersonPayload) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = CastPayload.DESCRIPTIONS + mapOf(
            "SeedCast.you" to "The player's character; their secret is empty",
            "SeedCast.them" to "The person the premise names",
        )

        val EXAMPLE = SeedCastPayload(
            you = PersonPayload(
                role = "night-shift nurse",
                name = "Noor Haddad",
                properties = listOf(PropertyPayload("Age", "thirty-one"), PropertyPayload("Gender", "woman")),
                looks = listOf("scrubs under a raincoat", "hair in a pencil-pinned knot"),
                personality = listOf("dry", "tired", "kind"),
                speech = "Quick, with jokes she doesn't wait to land",
                voiceLines = listOf("I can explain, and most of it is even true.", "Sit. No, the other chair."),
                wants = "Three days off without anyone asking why",
                flaw = "Lies to avoid a fuss",
                habit = HabitPayload("hums", "when she is cornered"),
                goodAt = "Calming people down",
                secret = "",
            ),
            them = CastPayload.EXAMPLE.people.single(),
        )
    }
}
