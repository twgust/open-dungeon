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
)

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
            is Outcome.Success -> GapResult.Judged(answer.value.claims.filter { it.quote.isNotBlank() })
        }
    }

    private companion object {
        val SYSTEM =
            """
            You check one character's line in an interactive story against everything that character was given to write it: who they are, what they know, and what they saw and heard. List every claim in the line about events, words, plans, secrets, or what anyone thinks or did, that goes beyond that material, and every place the character says they do not know.
            - invented: the line states as known, seen, heard, remembered or reported something of that kind which the material does not give them, whether or not it might be true. A made-up rumour, source or memory counts: "the quay says it was Fenn", "you told me so".
            - guessed: the line raises such a thing plainly as a guess, a hunch or one possibility, without claiming to know it.
            - unknown: the character says or shows that they do not know.
            Not claims: what the character does, feels or wants; what anyone in their place could see right now; what follows plainly from the material; ordinary knowledge of the setting.
            Quote the few words of the line for each claim, and say in a few words what it is about. List nothing when there is nothing.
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
        )

        val EXAMPLE = GapPayload(
            listOf(
                GapClaim("Oren said Fenn took it", GapKind.Invented, "what Oren said after Kael left"),
                GapClaim("I couldn't tell you", GapKind.Unknown, "what Oren thinks"),
            ),
        )
    }
}
