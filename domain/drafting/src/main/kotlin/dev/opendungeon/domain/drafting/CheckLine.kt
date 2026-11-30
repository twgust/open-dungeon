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

/**
 * Reads one person's line against what their [Cue] gave them, and says whether it fills in something the story kept
 * from them: words said after they left, a whisper they saw but did not hear, a secret, what happened where they were
 * not. Keeping people apart makes those gaps on purpose, and a voice left to itself papers over them with an
 * invention, so the check catches what no list of facts can.
 *
 * Colour the story never touched, a guess said as a guess, and anything the cue gave them are not its business.
 */
public interface CheckLine {
    /** Never fails: a check that cannot be made lets the line stand, so play is never held up by it. */
    public suspend operator fun invoke(cue: Cue, line: String, model: DraftingModel): LineCheck

    public companion object {
        /** Lets every line stand: for tests, and for play that opts out of checking. */
        public val None: CheckLine = object : CheckLine {
            override suspend fun invoke(cue: Cue, line: String, model: DraftingModel): LineCheck = LineCheck.Fine
        }
    }
}

public sealed interface LineCheck {
    public data object Fine : LineCheck

    /** The line claims to know what the cue kept from them. */
    public data class Overreaches(val claims: List<Overreach>) : LineCheck {
        init {
            require(claims.isNotEmpty()) { "A line that overreaches says how" }
        }
    }
}

/** One thing a line claims to know that nothing its speaker saw or heard gave them. */
public data class Overreach(
    /** The few words of the line that claim it. */
    val quote: String,
    /** What it is about, in a few words: "what Oren said after Kael left". */
    val about: String,
)

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCheckLine(private val generator: StructuredGenerator) : CheckLine {

    override suspend fun invoke(cue: Cue, line: String, model: DraftingModel): LineCheck {
        if (line.isBlank()) return LineCheck.Fine
        val view = cue.perspective
        val name = view.self.name ?: view.self.role ?: SOMEONE
        val request = StructuredRequest(
            model = model.model,
            messages = listOf(
                ChatMessage.System(SYSTEM),
                ChatMessage.User(
                    buildString {
                        append("Everything ").append(name).append(" was given:\n<<<\n")
                        append(VoicePrompt.messages(cue).last().text.trim())
                        append("\n>>>\n\nWhat ").append(name).append(" said and did:\n<<<\n").append(line.trim())
                        append("\n>>>")
                    },
                ),
            ),
            serializer = CheckPayload.serializer(),
            descriptions = CheckPayload.DESCRIPTIONS,
            examples = listOf(CheckPayload.EXAMPLE),
            tuning = model.tuning.copy(temperature = 0.0, maxTokens = null),
        )
        return when (val answer = generator.generate(request)) {
            is Outcome.Failure -> LineCheck.Fine
            is Outcome.Success ->
                answer.value.claims
                    .filter { it.quote.isNotBlank() && !it.isSupported }
                    .map { Overreach(it.quote.trim(), it.about.trim()) }
                    .let { if (it.isEmpty()) LineCheck.Fine else LineCheck.Overreaches(it) }
        }
    }

    private companion object {
        const val SOMEONE = "the speaker"

        val SYSTEM =
            """
            You check one character's line in an interactive story against everything that character was given to write it: who they are, what they know, what everyone knows, and what they saw and heard. Find only where the line fills in something the material shows exists and keeps from them: what was said after they left or before they came, what someone whispered, wrote or read where they could not follow, a secret that is not theirs, or what happened where they were not.
            For every such claim, first search the whole material for it. It is given if the material has it in any wording: as something they know, something everyone knows, something they were told, said themselves (a lie of their own included), or saw and heard in a scene, whoever told it: "you" telling them something gives it to them. Anything they were there for, they may remember and retell in their own words. Leave out what is given, and when unsure whether it is given, leave it out.
            List a claim only when the line states it as known, seen, heard, remembered or reported. Leave out a plain guess, hunch or question, saying they do not know, what they do, feel or want, what anyone in their place could see right now, what follows plainly from the material, ordinary knowledge of the setting, and colour the story never touches, such as a friend's name or a memory of their own past.
            For each claim, quote the few words of the line, say in a few words what it is about, and quote the words of the material that show what they missed. List nothing when there is nothing.
            """.trimIndent()
    }
}

/** What the check answers. Every field is required, so the schema stays valid for strict structured outputs. */
@Serializable
@SerialName("LineCheck")
internal data class CheckPayload(val claims: List<CheckClaim>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "LineCheck.claims" to "Every claim that fills in what the material keeps from the character",
            "Claim.quote" to "The few words of the line that make the claim",
            "Claim.about" to "What the claim is about, in a few words",
            "Claim.missed" to "The material's words that show what they missed, or empty",
        )

        val EXAMPLE = CheckPayload(
            listOf(
                CheckClaim("Oren said Fenn took it", "what Oren said after Kael left", "You ask Kael to wait outside"),
            ),
        )
    }
}

@Serializable
@SerialName("Claim")
internal data class CheckClaim(val quote: String, val about: String, val missed: String)

/**
 * Whether a claim's quoted material is the material giving it after all, rather than showing what was missed: words
 * that share most of the claim's own words give it.
 */
private val CheckClaim.isSupported: Boolean
    get() {
        val claimed = words(quote)
        if (claimed.isEmpty() || missed.isBlank()) return false
        val support = words(missed)
        return claimed.count { it in support } * 2 > claimed.size
    }

private fun words(text: String): Set<String> =
    text.lowercase().split(Regex("""[^\p{L}\p{N}']+""")).filterTo(HashSet()) { it.length > 2 }
