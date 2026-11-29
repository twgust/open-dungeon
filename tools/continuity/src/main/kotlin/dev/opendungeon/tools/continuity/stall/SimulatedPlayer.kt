package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.Serializable

/**
 * Plays the player's side of a story: reads the story as the player reads it and types the next turn, the way
 * [how] says this player plays. It is the stand-in for a person at the play screen, so it sees what they would see,
 * every beat whole, and nothing the narrator is given.
 */
internal interface SimulatedPlayer {
    suspend fun next(story: Story, how: String, model: ModelChoice): Outcome<PlayerTurn, GenerationError>
}

/** A turn as a player types it, and how they meant it. */
@Serializable
internal data class PlayerTurn(val mode: StallScene.Mode, val text: String)

@Inject
@ContributesBinding(AppScope::class)
internal class ModelPlayer(private val generator: StructuredGenerator) : SimulatedPlayer {

    override suspend fun next(story: Story, how: String, model: ModelChoice): Outcome<PlayerTurn, GenerationError> {
        val asked = listOf(ChatMessage.System(SYSTEM), ChatMessage.User(ask(story, how)))
        // A player never sends an empty turn; a model that answers with one is asked once more.
        val first = type(asked, model)
        if (first !is Outcome.Success || first.value.text.isNotEmpty()) return first
        val again = type(asked + ChatMessage.Assistant(EMPTY) + ChatMessage.User(NOT_EMPTY), model)
        return when {
            again is Outcome.Success && again.value.text.isEmpty() ->
                Outcome.Failure(GenerationError.SchemaMismatch("The player typed nothing, twice"))
            else -> again
        }
    }

    private suspend fun type(messages: List<ChatMessage>, model: ModelChoice): Outcome<PlayerTurn, GenerationError> {
        val request = StructuredRequest(
            model = model.model,
            messages = messages,
            serializer = PlayerTurn.serializer(),
            descriptions = DESCRIPTIONS,
            examples = listOf(PlayerTurn(StallScene.Mode.Do, "I grab the lamp off the wall and hold it out.")),
            tuning = model.tuning,
        )
        return when (val answer = generator.generate(request)) {
            is Outcome.Failure -> answer
            is Outcome.Success -> Outcome.Success(answer.value.copy(text = answer.value.text.trim()))
        }
    }

    private fun ask(story: Story, how: String): String = buildString {
        val you = story.setup.protagonist
        append("Your character: ")
        append(listOfNotNull(you?.name, you?.role).joinToString(", "))
        append("\n\nHow you play them: ").append(how)
        append("\n\nThe story so far:")
        story.beats.forEach { beat ->
            append("\n\n")
            append(
                when (beat.kind) {
                    Beat.Kind.Turn -> "[Your turn: ${beat.mode.word}] "
                    else -> "[Story] "
                },
            )
            append(beat.text)
        }
        append("\n\nType your next turn.")
    }

    private val TurnMode.word: String
        get() = when (this) {
            TurnMode.Do -> "what you do"
            TurnMode.Say -> "what you say aloud"
            TurnMode.Think -> "what you think"
            TurnMode.Story -> "your own words for the story"
        }

    private companion object {
        val SYSTEM =
            """
            You are a player of an interactive story app. A narrator writes the story; you play its main character, who the story calls "you". Each turn you type one short line, the way players type: in the first person, one or two sentences, saying what you do (do), what you say aloud (say), or what you think (think).
            Play your character the way you are told you play them, every turn, while reacting to what just happened in the story as a person in that moment would. Do not repeat your earlier turns word for word.
            Write only your own character's action, words or thought. Never write what happens because of it, nor what anyone else says or does: that is the narrator's.
            """.trimIndent()

        const val EMPTY = "{\"mode\": \"say\", \"text\": \"\"}"
        const val NOT_EMPTY = "That turn is empty. Type what you do, say or think: one or two sentences."

        val DESCRIPTIONS = mapOf(
            "PlayerTurn.mode" to "do, say or think",
            "PlayerTurn.text" to "The turn as typed: one or two sentences, first person",
        )
    }
}
