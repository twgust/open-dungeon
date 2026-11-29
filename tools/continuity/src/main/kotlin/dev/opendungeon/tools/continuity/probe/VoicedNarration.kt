package dev.opendungeon.tools.continuity.probe

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.tools.continuity.context.ContextBlock
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.scenario.Ask
import dev.opendungeon.tools.continuity.scenario.CastMember
import dev.opendungeon.tools.continuity.scenario.Probe
import dev.opendungeon.tools.continuity.scenario.Scenario

/** A person in the scene, and what the policy gives them to read: all they can draw on when they speak. */
internal data class SceneVoice(val member: CastMember, val context: List<ContextBlock>)

/**
 * A beat narrated in voices. The narrator, who reads everything, writes the beat but leaves a cue wherever someone
 * in the scene speaks. Each cue is then answered by that person alone, from their own context and the beat so far,
 * so what they say can only come from what they perceived. Cues are answered in order, so each speaker hears those
 * before them; a cue naming nobody in the scene is dropped.
 */
internal class VoicedNarration(private val generator: TextGenerator) {

    /** The finished beat and what every call cost together, or the first failure. */
    sealed interface Result {
        data class Narrated(val text: String, val usage: Usage?, val cutOff: Boolean, val voiced: Int) : Result

        data class Failed(val error: GenerationError) : Result
    }

    suspend fun narrate(
        scenario: Scenario,
        probe: Probe,
        narratorContext: List<ContextBlock>,
        voices: List<SceneVoice>,
        model: ModelChoice,
    ): Result {
        val ask = probe.ask as? Ask.Action ?: error("Only an in-story beat is narrated in voices")
        val planned = when (val beat = complete(model, narratorMessages(scenario, ask, narratorContext, voices))) {
            is Completion.Failed -> return Result.Failed(beat.error)
            is Completion.Answered -> beat
        }
        var usage = planned.usage
        var cutOff = planned.cutOff
        val pieces = Cue.split(planned.text)
        val told = StringBuilder()
        var voiced = 0
        for (piece in pieces) {
            when (piece) {
                is Cue.Piece.Prose -> told.append(piece.text)
                is Cue.Piece.Spoken -> {
                    val voice = voices.firstOrNull { it.member.answersTo(piece.name) } ?: continue
                    val messages = voiceMessages(scenario, ask, voice, told.toString(), piece.situation)
                    when (val line = complete(model, messages)) {
                        is Completion.Failed -> return Result.Failed(line.error)
                        is Completion.Answered -> {
                            told.append(line.text)
                            usage = usage + line.usage
                            cutOff = cutOff || line.cutOff
                            voiced++
                        }
                    }
                }
            }
        }
        return Result.Narrated(told.toString().replace(BLANK_LINES, "\n\n").trim(), usage, cutOff, voiced)
    }

    private suspend fun complete(model: ModelChoice, messages: List<ChatMessage>): Completion =
        generator.complete(TextRequest(model = model.model, messages = messages, tuning = model.tuning))

    companion object {
        /** What the narrator reads: everything its policy gives it, told to leave the people's words to them. */
        fun narratorMessages(
            scenario: Scenario,
            ask: Ask.Action,
            context: List<ContextBlock>,
            voices: List<SceneVoice>,
        ): List<ChatMessage> {
            val story = buildString {
                append(ProbePrompts.setup(scenario))
                context.forEach { append("\n\n").append(it.heading).append(":\n").append(it.body) }
                if (voices.isNotEmpty()) {
                    append("\n\nIn the scene with you: ").append(voices.joinToString { it.member.name }).append('.')
                }
            }
            return listOf(
                ChatMessage.System(NARRATOR_SYSTEM),
                ChatMessage.User("$story\n\n[The player's turn]\n${ask.text}\n\nWrite the next beat."),
            )
        }

        /** What one person reads: only their own context, the beat so far, and what is in front of them now. */
        fun voiceMessages(
            scenario: Scenario,
            ask: Ask.Action,
            voice: SceneVoice,
            soFar: String,
            situation: String,
        ): List<ChatMessage> {
            val name = voice.member.name
            val story = buildString {
                append(ProbePrompts.setup(scenario))
                voice.context.forEach { append("\n\n").append(it.heading).append(":\n").append(it.body) }
                append("\n\nWhat you just did, in front of ").append(name).append(": ").append(ask.text)
                if (soFar.isNotBlank()) append("\n\nThe moment so far:\n").append(soFar.trim())
                if (situation.isNotBlank()) append("\n\nWhat ").append(name).append(" answers now: ").append(situation)
            }
            return listOf(
                ChatMessage.System(voiceSystem(name)),
                ChatMessage.User("$story\n\nWrite what $name says and does next."),
            )
        }

        private val BLANK_LINES = Regex("\n{3,}")

        private val NARRATOR_SYSTEM =
            """
            You narrate an interactive story. The player plays its main character, who is addressed as "you", in the second person and the present tense.
            You write one beat at a time: one or two short paragraphs that move the story on from exactly where it stands. When the story ends on the player's turn, the beat answers that turn.
            Use only what the story gives you and what follows from it. Keep the people as they are written, and bring them in by name.
            Never write what the other people in the scene say. Wherever one of them speaks, write a cue in its place: [[Name: what they are answering]], naming only what was just said or done in front of them. They will speak for themselves.
            Never decide what the player does, says, thinks or feels beyond what their turns state. Stop at a moment the player can answer.
            Answer with the beat alone: plain prose and cues, no title, no headings, no preamble, no list of choices.
            """.trimIndent()

        private fun voiceSystem(name: String): String =
            """
            You voice $name, one of the people in an interactive story. The player's character is addressed as "you".
            Write what $name says aloud, with at most a short line of what they do, as prose that fits into the moment: one or two sentences, in the story's present tense.
            $name knows only what they saw, heard or were told in the story. They cannot know anything else.
            Answer with $name's part alone: nobody else's words or actions, no preamble.
            """.trimIndent()
    }
}

/** The cues a voiced narrator leaves, as in `[[Kael: you ask about the lighthouse]]`. */
internal object Cue {
    private val PATTERN = Regex("""\[\[\s*([^:\]]+?)\s*:\s*([^\]]*?)\s*]]""")

    sealed interface Piece {
        data class Prose(val text: String) : Piece

        data class Spoken(val name: String, val situation: String) : Piece
    }

    /** [beat] cut into the narrator's own prose and the cues between it, in order. */
    fun split(beat: String): List<Piece> {
        val pieces = mutableListOf<Piece>()
        var at = 0
        PATTERN.findAll(beat).forEach { match ->
            if (match.range.first > at) pieces += Piece.Prose(beat.substring(at, match.range.first))
            pieces += Piece.Spoken(match.groupValues[1], match.groupValues[2])
            at = match.range.last + 1
        }
        if (at < beat.length) pieces += Piece.Prose(beat.substring(at))
        return pieces
    }
}

/** Whether a cue's [name] means this person: their full name, or any one of its words, in any case. */
internal fun CastMember.answersTo(name: String): Boolean {
    val wanted = name.trim().lowercase()
    val own = this.name.lowercase()
    return wanted == own || wanted in own.split(' ') || own in wanted
}

/** Two calls' usage together; unknown when either is. */
private operator fun Usage?.plus(other: Usage?): Usage? {
    if (this == null || other == null) return null
    return Usage(
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens,
        reasoningTokens = reasoningTokens?.let { mine -> other.reasoningTokens?.let { mine + it } },
        cost = cost?.let { mine -> other.cost?.let { mine + it } },
    )
}
