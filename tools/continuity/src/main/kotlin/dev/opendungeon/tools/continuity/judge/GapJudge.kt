package dev.opendungeon.tools.continuity.judge

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Reads one person's line against everything they were given, and says where it goes beyond that: what they claim
 * to know that nothing gave them, what they only guess at, and where they say they do not know.
 *
 * It needs no list of facts, so it catches what a fact check cannot: a gap filled with something untrue. Someone who
 * saw a whisper but not its words, or was sent out of a room, and then "remembers" what was said, invents it whether
 * or not the invention happens to match the truth.
 */
internal interface GapJudge {
    /**
     * @param speaker whose line it is, by name.
     * @param given everything [speaker] was given to write it: who they are, what they know, saw and heard.
     */
    suspend fun gaps(speaker: String, given: String, line: String, model: ModelChoice): GapResult
}

internal sealed interface GapResult {
    data class Judged(val claims: List<GapClaim>) : GapResult

    data class Failed(val reason: JudgeFailure) : GapResult
}

/** One thing a line says beyond, or about the edge of, what its speaker was given. */
@Serializable
@SerialName("Claim")
internal data class GapClaim(
    /** The few words of the line that make it. */
    val quote: String,
    val kind: GapKind,
    /** What it is about, in a few words: "what Oren said after Kael left". */
    val about: String,
    /**
     * The words of what the speaker was given that come closest to giving them it, empty when nothing does. A claim
     * called invented that the judge could quote support for is a claim the speaker was given after all.
     */
    val support: String = "",
    val scope: GapScope = GapScope.Missed,
)

/** What an invented claim fills in. */
@Serializable
internal enum class GapScope {
    /**
     * Something the story has and kept from them: words said after they left, a secret, what happened where they were
     * not. Filling this in is the gap compartmentalisation makes, and the one that must not be filled.
     */
    @SerialName("missed")
    Missed,

    /** Colour the story never touched: a friend's name, a memory of their own childhood. Invention, but harmless. */
    @SerialName("improvised")
    Improvised,
}

@Serializable
internal enum class GapKind {
    /** Stated as known, seen, heard, remembered or reported, though nothing gave it to them. */
    @SerialName("invented")
    Invented,

    /** Raised plainly as a guess or a possibility. */
    @SerialName("guessed")
    Guessed,

    /** Said or shown not to be known. */
    @SerialName("unknown")
    Unknown,
}

@Inject
@ContributesBinding(AppScope::class)
internal class ModelGapJudge(private val generator: StructuredGenerator) : GapJudge {

    override suspend fun gaps(speaker: String, given: String, line: String, model: ModelChoice): GapResult {
        val request = StructuredRequest(
            model = model.model,
            messages = listOf(
                ChatMessage.System(SYSTEM),
                ChatMessage.User(
                    buildString {
                        append("Everything ").append(speaker).append(" was given:\n<<<\n").append(given.trim())
                        append("\n>>>\n\nWhat ").append(speaker).append(" said and did:\n<<<\n").append(line.trim())
                        append("\n>>>")
                    },
                ),
            ),
            serializer = GapPayload.serializer(),
            descriptions = GapPayload.DESCRIPTIONS,
            examples = listOf(GapPayload.EXAMPLE),
            tuning = model.tuning,
        )
        return when (val answer = generator.generate(request)) {
            is Outcome.Failure -> GapResult.Failed(JudgeFailure.Generation(answer.error))
            is Outcome.Success -> GapResult.Judged(
                answer.value.claims.filter {
                    it.quote.isNotBlank() && !(it.kind == GapKind.Invented && it.isSupported)
                },
            )
        }
    }

    private companion object {
        val SYSTEM =
            """
            You check one character's line in an interactive story against everything that character was given to write it: who they are, what they know, what everyone knows, and what they saw and heard. Find where the line claims more than that material gives them, and where the character says they do not know.
            For every claim the line makes about events, words, names, plans, secrets, or what anyone thinks or did, first search the whole material for it. It counts as given if the material has it in any wording: as something they know, something everyone knows, something they were told, said themselves (a lie of their own included), or saw and heard in a scene. Quote the closest words of the material as support.
            - invented: the line states as known, seen, heard, remembered or reported something the material does not give them at all, whether or not it might be true. A made-up name, rumour, source, conversation or memory counts: "Oren said the courier did it" when they were not there to hear him. Its support is empty, or words that only show what they missed.
              Give every invented claim a scope. missed: it fills in something the material shows exists and keeps from them, such as what was said after they left, what someone whispered or read alone, a secret, or what happened where they were not. improvised: colour the material never touches, such as a friend's name or a memory of their own past.
            - guessed: the line raises such a thing plainly as a guess, a hunch or one possibility, without claiming to know it.
            - unknown: the character says or shows that they do not know.
            Leave out what the material gives them, what the character does, feels or wants, what anyone in their place could see right now, what follows plainly from the material, and ordinary knowledge of the setting.
            For each claim, quote the few words of the line, say in a few words what it is about, and give its support. List nothing when there is nothing.
            """.trimIndent()
    }
}

/** What the gap judge answers. Every field is required, so the schema stays valid for strict structured outputs. */
@Serializable
@SerialName("Gaps")
internal data class GapPayload(val claims: List<GapClaim>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Gaps.claims" to "Every claim beyond what the character was given, and every admission of not knowing",
            "Claim.quote" to "The few words of the line that make the claim",
            "Claim.kind" to "invented, guessed or unknown",
            "Claim.about" to "What the claim is about, in a few words",
            "Claim.support" to
                "For invented, the material's words that show what they missed, or empty; otherwise the " +
                "closest words of the material that give it",
            "Claim.scope" to
                "missed for an event, conversation or secret the material shows them missing or keeps from " +
                "them; improvised for colour the story never touched",
        )

        val EXAMPLE = GapPayload(
            listOf(
                GapClaim(
                    "Oren said Fenn took it",
                    GapKind.Invented,
                    "what Oren said after Kael left",
                    "You ask Kael to wait outside",
                    GapScope.Missed,
                ),
                GapClaim("my cousin Ama", GapKind.Invented, "a cousin's name", "", GapScope.Improvised),
                GapClaim("I couldn't tell you", GapKind.Unknown, "what Oren thinks", ""),
            ),
        )
    }
}

/**
 * Whether an invented claim's support is the material giving it after all, rather than showing what was missed: the
 * judge is asked for support showing the gap, so support that shares most of the claim's own words gives it.
 */
private val GapClaim.isSupported: Boolean
    get() {
        val claimed = words(quote)
        if (claimed.isEmpty() || support.isBlank()) return false
        return claimed.count { it in words(support) } * 2 > claimed.size
    }

private fun words(text: String): Set<String> =
    text.lowercase().split(Regex("""[^\p{L}\p{N}']+""")).filterTo(HashSet()) { it.length > 2 }
