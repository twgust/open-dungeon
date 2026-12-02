package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.Voice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Writes new people for a story: who they are, what they want, how they sound, and what they hide. */
public interface CastPeople {
    /**
     * Up to [count] people who fit [draft] and are none of those already in it. Each has a want and a
     * [Secret.Sealed] secret, which the player never sees, and a name from the story's naming tradition,
     * chosen from names offered up front and held to it after: see [PrepareNaming] and [FitNames]. Someone
     * whose name could not be made to fit is left out. Fails with [DraftingError.Unusable] when the model
     * named nobody usable.
     */
    public suspend operator fun invoke(
        draft: StoryDraft,
        model: DraftingModel,
        count: Int = DEFAULT_COUNT,
    ): Outcome<List<Character>, DraftingError>

    public companion object {
        public const val DEFAULT_COUNT: Int = 3
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCastPeople(
    private val generator: StructuredGenerator,
    private val ids: IdGenerator,
    private val prepareNaming: PrepareNaming,
    private val fitNames: FitNames,
    private val rules: NameRules,
    guide: NamingGuide,
    sentences: SentenceBuilder,
) : CastPeople {

    private val prompt = CastPrompt(StoryBrief(sentences), NamingNotes(guide))

    override suspend fun invoke(
        draft: StoryDraft,
        model: DraftingModel,
        count: Int,
    ): Outcome<List<Character>, DraftingError> {
        require(count >= 1) { "Cast at least one person, not $count" }
        return when (val naming = prepareNaming(draft, model)) {
            is Outcome.Failure -> naming
            is Outcome.Success -> cast(draft, naming.value, model, count)
        }
    }

    private suspend fun cast(
        draft: StoryDraft,
        naming: Naming,
        model: DraftingModel,
        count: Int,
    ): Outcome<List<Character>, DraftingError> {
        val request = StructuredRequest(
            model = model.model,
            messages = prompt.messages(draft, naming, count),
            serializer = CastPayload.serializer(),
            descriptions = CastPayload.DESCRIPTIONS,
            examples = listOf(CastPayload.EXAMPLE),
            tuning = model.tuning,
            sessionId = draft.id.value,
        )
        val cast = when (val answer = generator.generate(request)) {
            is Outcome.Failure -> return Outcome.Failure(DraftingError.Generation(answer.error))
            is Outcome.Success -> answer.value
        }
        val taken = draft.cast.mapNotNullTo(HashSet()) { it.character.name?.lowercase() }
        val people = cast.people
            .mapNotNull { it.toCharacter() }
            .distinctBy { it.name?.lowercase() }
            .filterNot { it.name?.lowercase() in taken }
            .take(count)
        if (people.isEmpty()) return Outcome.Failure(DraftingError.Unusable)
        return when (val named = fitNames(people, draft, naming, model)) {
            is Outcome.Success -> Outcome.Success(named.value)
            // Better fewer people than a name that does not fit: the rest of the cast is still good.
            is Outcome.Failure -> people.filter { rules.judge(it, naming.tradition) == NameVerdict.Fits }
                .takeIf(List<Character>::isNotEmpty)
                ?.let { Outcome.Success(it) }
                ?: named
        }
    }

    /** Someone without a name cannot be put in a sentence, so they are left out. */
    private fun PersonPayload.toCharacter(): Character? =
        toCharacter(CharacterId(ids.next()), secret.clean()?.let(Secret::Sealed) ?: Secret.None)
}

/** The instructions and the ask for new people. */
internal class CastPrompt(private val brief: StoryBrief, private val notes: NamingNotes) {

    fun messages(draft: StoryDraft, naming: Naming, count: Int): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
        ChatMessage.User(
            buildString {
                append(brief.of(draft, withPremise = true))
                append("\n\n")
                append(notes.of(draft, naming))
                val already = draft.cast.mapNotNull { it.character.tag() }
                if (already.isNotEmpty()) {
                    append("\n\nAlready in the story, so cast someone else:")
                    already.forEach { append("\n- $it") }
                }
                append("\n\nCast ${count.people()}.")
            },
        ),
    )

    private fun Int.people(): String = if (this == 1) "one person" else "$this people"

    private companion object {
        val SYSTEM =
            """
            You cast the people the player meets in an interactive story. The player plays its main character, who is addressed as "you"; never cast them.
            Each person is distinct from the others, belongs in this story's world, and has a name that fits it.
            Nobody has to be human: a person may be a starship's mind, a galactic emperor or a talking cat, whatever this story's world holds.
            Give each one their properties under labels that fit them: always their age, in whatever terms fit what they are, then anything else that matters, such as species, gender, title or where they are.
            Give each one something concrete they want, a habit and what sets it off, two lines they would say, and a secret.
            The secret is never shown to the player. Make it one that would change the story if it came out.
            Keep every field to a phrase or one short sentence.
            """.trimIndent()
    }
}

/** What the model answers. Every field is required, so the schema stays valid for strict structured outputs. */
@Serializable
@SerialName("Cast")
internal data class CastPayload(val people: List<PersonPayload>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Cast.people" to "The people, in the order they matter to the story",
            "Person.role" to "What they are to the story, lower case, e.g. \"reliquary keeper\"",
            "Person.name" to "Their name",
            "Person.properties" to
                "What is true of them when the story begins: Age first, then what else matters, such as " +
                "Species, Gender or Title. Leave out what the story would not show",
            "Property.label" to "A short label, capitalised, e.g. \"Age\" or \"Species\"",
            "Property.value" to "The value, a word or a short phrase, e.g. \"fifty\" or \"house cat\"",
            "Person.looks" to "One to three things about how they look, each a short phrase",
            "Person.personality" to "Two or three traits, one or two words each",
            "Person.speech" to "How they speak",
            "Person.voiceLines" to "Two lines of their dialogue, without quotation marks",
            "Person.wants" to "What they want, concretely",
            "Person.flaw" to "The flaw that gets in their way",
            "Person.habit" to "A habit and what sets it off",
            "Habit.behaviour" to "What they do, e.g. \"counts the coins twice\"",
            "Habit.trigger" to "When they do it, e.g. \"when she is lying\"",
            "Person.goodAt" to "What they are good at",
            "Person.secret" to "What they hide; never shown to the player",
        )

        val EXAMPLE = CastPayload(
            listOf(
                PersonPayload(
                    role = "reliquary keeper",
                    name = "Ruth Pennick",
                    properties = listOf(PropertyPayload("Age", "fifty"), PropertyPayload("Gender", "woman")),
                    looks = listOf("ink-stained fingers", "a coat two winters too thin"),
                    personality = listOf("patient", "dry"),
                    speech = "Short sentences, never a question she can avoid",
                    voiceLines = listOf("Saints don't haggle. I do.", "Put it on the table where I can see it."),
                    wants = "To buy back the relic her brother sold",
                    flaw = "Trusts paper more than people",
                    habit = HabitPayload("counts the coins twice", "when she is lying"),
                    goodAt = "Spotting a forged seal",
                    secret = "She forged the relic herself, years ago",
                ),
            ),
        )
    }
}

@Serializable
@SerialName("Person")
internal data class PersonPayload(
    val role: String,
    val name: String,
    val properties: List<PropertyPayload>,
    val looks: List<String>,
    val personality: List<String>,
    val speech: String,
    val voiceLines: List<String>,
    val wants: String,
    val flaw: String,
    val habit: HabitPayload,
    val goodAt: String,
    val secret: String,
)

/**
 * The person the model wrote, as [id] with [secret], or `null` when they have no name. Blank answers read as
 * nothing, and a label given twice keeps its first value.
 */
internal fun PersonPayload.toCharacter(id: CharacterId, secret: Secret): Character? {
    val name = name.clean() ?: return null
    val labelled = properties
        .mapNotNull { property ->
            val label = property.label.clean() ?: return@mapNotNull null
            property.value.clean()?.let { Property(label, it) }
        }
        .distinctBy(Property::key)
    return Character(
        id = id,
        role = role.clean(),
        name = name,
        properties = labelled,
        personality = personality.mapNotNull { it.clean() },
        wants = wants.clean(),
        flaw = flaw.clean(),
        goodAt = goodAt.clean(),
        voice = Voice(
            style = speech.clean(),
            examples = voiceLines.mapNotNull { it.clean()?.removeSurrounding("\"") },
        ),
        habits = listOfNotNull(habit.behaviour.clean()?.let { Habit(it, habit.trigger.clean()) }),
        features = looks.mapNotNull { it.clean()?.let(::Feature) },
        secret = secret,
    )
}

internal fun String.clean(): String? = trim().takeIf(String::isNotEmpty)

@Serializable
@SerialName("Property")
internal data class PropertyPayload(val label: String, val value: String)

@Serializable
@SerialName("Habit")
internal data class HabitPayload(val behaviour: String, val trigger: String)
