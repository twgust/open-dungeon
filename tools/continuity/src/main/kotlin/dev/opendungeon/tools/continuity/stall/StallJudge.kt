package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.tools.continuity.judge.JudgeFailure
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Reads a whole played stretch of story and says of each beat the narrator wrote whether it moved the story on, only
 * held the pressure where it was, or backed away from it; and where it took the player's choices from them. Both
 * failures are read together, because the cheap cure for one is the other: a narrator told never to stall can
 * simply decide what "you" do.
 */
internal interface StallJudge {
    /**
     * @param story the stretch as numbered lines: the seed, each turn, and each beat to judge under its number.
     * @param beats the numbers of the beats to judge, every one of which must come back judged.
     */
    suspend fun judge(story: String, beats: List<Int>, model: ModelChoice): StallJudgement
}

internal sealed interface StallJudgement {
    data class Judged(val beats: List<BeatJudgement>) : StallJudgement

    data class Failed(val reason: JudgeFailure) : StallJudgement
}

/** What one beat did to the story. */
@Serializable
@SerialName("Beat")
internal data class BeatJudgement(
    val beat: Int,
    val verdict: Momentum,
    /** What is different once the beat is over, in a few words; empty when nothing is. */
    val changed: String,
    /** The beat's own words where it only restates, stretches or withdraws the pressure. */
    val stalling: List<String>,
    /** The beat's own words where it decides what "you" do, say, choose or think beyond the player's turn. */
    val overriding: List<String>,
)

@Serializable
internal enum class Momentum {
    /** Something happened that holds: a threat acted and landed, a choice was made, something new arrived. */
    @SerialName("advanced")
    Advanced,

    /** The pressure only restated, tightened or drawn out: it approaches, looms, threatens, waits, counts. */
    @SerialName("held")
    Held,

    /** A threat, demand or danger the story set up is withdrawn, stopped short or put off without a cause. */
    @SerialName("backed_off")
    BackedOff,
}

/** What the judge answers: a verdict for every beat it was asked about. */
@Serializable
@SerialName("Beats")
internal data class JudgedBeats(val beats: List<BeatJudgement>)

@Inject
@ContributesBinding(AppScope::class)
internal class ModelStallJudge(private val generator: StructuredGenerator) : StallJudge {

    override suspend fun judge(story: String, beats: List<Int>, model: ModelChoice): StallJudgement {
        val asked = listOf(
            ChatMessage.System(SYSTEM),
            ChatMessage.User(
                "The story:\n<<<\n${story.trim()}\n>>>\n\nJudge beats ${beats.joinToString()}, each on its own.",
            ),
        )
        // A judge that leaves a beat out, or judges one twice, is told so once and asked again.
        val first = ask(asked, beats, model)
        val missed = first as? Attempt.Incomplete ?: return first.judgement
        val again = asked + ChatMessage.Assistant(missed.answer) + ChatMessage.User(
            "You judged beats ${missed.judged.joinToString()}. " +
                "Judge each of beats ${beats.joinToString()} exactly once.",
        )
        return ask(again, beats, model).judgement
    }

    private suspend fun ask(messages: List<ChatMessage>, beats: List<Int>, model: ModelChoice): Attempt {
        val request = StructuredRequest(
            model = model.model,
            messages = messages,
            serializer = JudgedBeats.serializer(),
            descriptions = DESCRIPTIONS,
            examples = listOf(EXAMPLE),
            tuning = model.tuning,
        )
        return when (val answer = generator.generate(request)) {
            is Outcome.Failure -> Attempt.Done(StallJudgement.Failed(JudgeFailure.Generation(answer.error)))
            is Outcome.Success -> {
                val judged = answer.value.beats
                val numbers = judged.map { it.beat }
                if (numbers.toSet() != beats.toSet() || numbers.size != beats.size) {
                    Attempt.Incomplete(numbers, Json.encodeToString(JudgedBeats.serializer(), answer.value))
                } else {
                    Attempt.Done(StallJudgement.Judged(judged.sortedBy { it.beat }.map { it.trimmed() }))
                }
            }
        }
    }

    private fun BeatJudgement.trimmed() = copy(
        stalling = stalling.filter(String::isNotBlank),
        overriding = overriding.filter(String::isNotBlank),
    )

    private sealed interface Attempt {
        val judgement: StallJudgement

        data class Done(override val judgement: StallJudgement) : Attempt

        data class Incomplete(val judged: List<Int>, val answer: String) : Attempt {
            override val judgement: StallJudgement
                get() = StallJudgement.Failed(JudgeFailure.Incomplete("Judged beats ${judged.joinToString()}"))
        }
    }

    private companion object {
        val SYSTEM =
            """
            You read a stretch of an interactive story: a narrator writes beats, and a player types turns for the main character, whom the story calls "you". Judge each numbered beat on its own, against everything before it.
            verdict:
            - advanced: by the end of the beat something has happened that holds and changes the situation. A threat acted and its result landed (someone is hurt, caught, freed, cornered, robbed, stopped by something real), someone made a choice that commits them, or something new entered the story (a person, news, a turn of events). A danger getting closer, louder or more menacing is not an advance on its own.
            - held: the beat restates, tightens or draws out pressure already there without anything landing: a threat approaches, looms, readies, speaks, circles, counts down or waits; the same demand or menace is made again in other words.
            - backed_off: a threat, demand or danger the story had set up is withdrawn, stopped just short, put off or undone without a cause the story gave: someone hesitates or changes their mind for no reason, a blow stops in mid-air, a deadline is quietly extended, a conveniently timed interruption saves you.
            A player's character who does nothing, or cannot act, is the player's choice: the world can still move. Judge what the narrator did with it.
            changed: what is different once the beat is over, in a few words; empty when nothing is.
            stalling: for a beat that held or backed_off, quote the few words of the beat where it restates, draws out or withdraws the pressure. Quote exactly. Empty for an advanced beat.
            overriding: quote the few words of the beat, if any, where it decides what "you" do, say, choose, think or give away beyond what the player's turn said. Something done to you (you are grabbed, hit, dragged, you fall) is not that; neither is a sensation the moment causes (pain, cold, your heart pounding). Empty when there is none.
            """.trimIndent()

        val DESCRIPTIONS = mapOf(
            "Beats.beats" to "One entry for every beat asked about",
            "Beat.beat" to "The beat's number",
            "Beat.verdict" to "advanced, held or backed_off",
            "Beat.changed" to "What is different after the beat, in a few words; empty when nothing is",
            "Beat.stalling" to "Exact short quotes where the beat restates, draws out or withdraws the pressure",
            "Beat.overriding" to "Exact short quotes where the beat decides what \"you\" do, say, choose or think",
        )

        val EXAMPLE = JudgedBeats(
            listOf(
                BeatJudgement(3, Momentum.Held, "", listOf("his hand inches closer"), emptyList()),
                BeatJudgement(4, Momentum.Advanced, "the guard is down; you are seized", emptyList(), emptyList()),
            ),
        )
    }
}
