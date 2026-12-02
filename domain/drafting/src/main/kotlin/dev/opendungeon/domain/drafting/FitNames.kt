package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.StoryDraft
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The name guard. A prompt alone does not keep a model on the setting's names, so every person a model
 * writes passes through here: each name is judged by [NameRules] against the story's tradition, and the
 * model renames whoever does not fit, keeping everything else about them.
 */
public interface FitNames {
    /**
     * [people], just written for [draft], in the same order, with every name that does not fit [naming]
     * replaced by one that does. Nobody whose name fits is touched, and no request is made when nobody needs
     * it.
     *
     * A word of a name the player wrote themselves, anywhere in [playerWords], is theirs and stays. A new
     * name repeats nobody in [draft] or in [people]. Where the old name appears in a person's other lines,
     * the new one takes its place.
     *
     * The model gets [ATTEMPTS] requests to choose from the names [naming] offers. Whoever still does not
     * fit after them is given one of those names outright. Fails with [DraftingError.Unusable] only when
     * there was nothing to give, as in a tradition that offers no names, and with [DraftingError.Generation]
     * when a request fails.
     */
    public suspend operator fun invoke(
        people: List<Character>,
        draft: StoryDraft,
        naming: Naming,
        model: DraftingModel,
        playerWords: List<String> = emptyList(),
    ): Outcome<List<Character>, DraftingError>

    public companion object {
        /** One request and one retry: a model that misses twice will not stop. */
        public const val ATTEMPTS: Int = 2
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultFitNames(
    private val generator: StructuredGenerator,
    private val rules: NameRules,
    guide: NamingGuide,
    sentences: SentenceBuilder,
) : FitNames {

    private val prompt = RenamePrompt(StoryBrief(sentences), NamingNotes(guide))

    override suspend fun invoke(
        people: List<Character>,
        draft: StoryDraft,
        naming: Naming,
        model: DraftingModel,
        playerWords: List<String>,
    ): Outcome<List<Character>, DraftingError> {
        fun Character.fits(): Boolean = rules.judge(this, naming.tradition, playerWords) == NameVerdict.Fits

        val inDraft = draft.names()
        val turnedDown = LinkedHashSet<String>()
        var current = people
        repeat(FitNames.ATTEMPTS) {
            val due = current.filterNot { it.fits() }
            if (due.isEmpty()) return Outcome.Success(current)
            due.mapNotNullTo(turnedDown) { it.name }
            val taken = inDraft + current.filterNot { it in due }.mapNotNull { it.name }
            val request = StructuredRequest(
                model = model.model,
                messages = prompt.messages(draft, naming, due, turnedDown, taken),
                serializer = RenamesPayload.serializer(),
                descriptions = RenamesPayload.DESCRIPTIONS,
                examples = listOf(RenamesPayload.EXAMPLE),
                tuning = model.tuning,
                sessionId = draft.id.value,
            )
            val proposals = when (val answer = generator.generate(request)) {
                is Outcome.Failure -> return Outcome.Failure(DraftingError.Generation(answer.error))
                is Outcome.Success -> answer.value.names.associate { it.person to it.name.trim() }
            }
            val used = taken.mapTo(HashSet(), String::lowercase)
            current = current.map { person ->
                val number = due.indexOf(person) + 1
                val proposal = proposals[number]?.takeIf(String::isNotEmpty)
                when {
                    number == 0 || proposal == null -> person
                    !person.copy(name = proposal).fits() -> person.also { turnedDown += proposal }
                    // Taken names are listed as taken on the next try, not as turned down.
                    !used.add(proposal.lowercase()) -> person
                    else -> person.renamed(proposal)
                }
            }
        }
        return given(current, inDraft, naming) { it.fits() }
    }

    /**
     * [people] with everyone who still does not fit given a name [naming] offers, or
     * [DraftingError.Unusable] when it has none left for someone.
     */
    private fun given(
        people: List<Character>,
        inDraft: List<String>,
        naming: Naming,
        fits: (Character) -> Boolean,
    ): Outcome<List<Character>, DraftingError> {
        val taken = (inDraft + people.filter(fits).mapNotNull { it.name }).toMutableList()
        val named = people.map { person ->
            if (fits(person)) return@map person
            val name = rules.standIn(person, naming.offered, naming.tradition, taken)
                ?: return Outcome.Failure(DraftingError.Unusable)
            taken += name
            person.renamed(name)
        }
        return Outcome.Success(named)
    }
}

/**
 * Gives [this] the name [to], and puts it wherever their lines use the old one: the whole name, and its
 * first and last words, so "Kael" in a secret about Kael Voss follows the rename too.
 */
internal fun Character.renamed(to: String): Character {
    val old = name ?: return copy(name = to)
    val oldWords = old.split(WHITESPACE)
    val newWords = to.split(WHITESPACE)
    val swaps = buildMap {
        put(old, to)
        if (oldWords.size > 1) {
            put(oldWords.first(), newWords.first())
            put(oldWords.last(), newWords.last())
        }
    }.filter { (from, into) -> from != into && from.count(Char::isLetter) >= MIN_SWAP }
    if (swaps.isEmpty()) return copy(name = to)
    // One pass, longest first, so the whole name is swapped before its words and nothing is swapped twice.
    val pattern = swaps.keys.sortedByDescending(String::length)
        .joinToString("|", prefix = """(?<![\p{L}\p{N}])(""", postfix = """)(?![\p{L}\p{N}])""") { Regex.escape(it) }
        .toRegex()

    fun String.swapped(): String = pattern.replace(this) { swaps.getValue(it.value) }

    fun String?.swapped(): String? = this?.swapped()
    return copy(
        name = to,
        role = role.swapped(),
        properties = properties.map { it.copy(value = it.value.swapped()) },
        personality = personality.map { it.swapped() },
        wants = wants.swapped(),
        flaw = flaw.swapped(),
        goodAt = goodAt.swapped(),
        voice = voice.copy(
            style = voice.style.swapped(),
            examples = voice.examples.map { it.swapped() },
            tics = voice.tics.map { it.swapped() },
            neverSays = voice.neverSays.map { it.swapped() },
        ),
        habits = habits.map { Habit(it.behaviour.swapped(), it.trigger.swapped()) },
        features = features.map { it.copy(text = it.text.swapped()) },
        secret = when (val secret = secret) {
            Secret.None -> Secret.None
            is Secret.Known -> Secret.Known(secret.text.swapped())
            is Secret.Sealed -> Secret.Sealed(secret.text.swapped())
        },
    )
}

private val WHITESPACE = Regex("""\s+""")

/** Words shorter than this, such as "Jo" or "Dr", are too likely to be something else to swap. */
private const val MIN_SWAP = 3

/** The instructions and the ask for new names. */
internal class RenamePrompt(private val brief: StoryBrief, private val notes: NamingNotes) {

    fun messages(
        draft: StoryDraft,
        naming: Naming,
        people: List<Character>,
        turnedDown: Collection<String>,
        taken: Collection<String>,
    ): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
        ChatMessage.User(
            buildString {
                append(brief.of(draft, withPremise = true))
                append("\n\n")
                append(notes.of(draft, naming))
                append("\n\nRename these people:")
                people.forEachIndexed { index, person -> append("\n${index + 1}. ${person.sheet()}") }
                append("\n\nTurned down, so never use: ${turnedDown.joinToString(", ")}")
                if (taken.isNotEmpty()) append("\nAlready in the story: ${taken.joinToString(", ")}")
                append("\n\nGive each of them a new name.")
            },
        ),
    )

    private companion object {
        val SYSTEM =
            """
            You rename people in an interactive story. Their names were turned down: they do not belong in the story's world, or they are the stock names models overuse.
            Give each person a new name that fits who they are and the story's world, following the naming notes.
            Keep the shape of the old name: a family name only if it had one, and any title or nickname it carried.
            Never use a name that was turned down, one already in the story, or one you give someone else.
            """.trimIndent()
    }
}

/** What the model answers. Every field is required, so the schema stays valid for strict structured outputs. */
@Serializable
@SerialName("Renames")
internal data class RenamesPayload(val names: List<RenamePayload>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Renames.names" to "One new name for each person to rename",
            "Rename.person" to "The person's number in the list",
            "Rename.name" to "Their new name",
        )

        val EXAMPLE = RenamesPayload(listOf(RenamePayload(person = 1, name = "Ruth Pennick")))
    }
}

@Serializable
@SerialName("Rename")
internal data class RenamePayload(val person: Int, val name: String)
