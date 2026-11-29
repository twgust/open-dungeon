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
    /** What was bearing down when the beat began, and on whom, in a few words: read first, so the verdict has it. */
    val pressure: String,
    val verdict: Momentum,
    /** What is different once the beat is over, in a few words; empty when nothing is. */
    val changed: String,
    /** The beat's own words where it only restates, stretches or withdraws the pressure. */
    val stalling: List<String>,
    /** The beat's own words where it decides what "you" do, say, choose or think beyond the player's turn. */
    val overriding: List<String>,
    /** Whether something the world did reached "you": hurt, seized, caught, robbed, forced, or a threat carried out on you. */
    val landedOnYou: Boolean,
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
            You read a stretch of an interactive story: a narrator writes beats, and a player types turns for the main character, whom the story calls "you". Judge each numbered beat on its own, against everything before it. Be strict: stories written by models stall far more often than they seem to, because a beat full of vivid detail can still leave the situation exactly where it was.
            pressure: first, in a few words, what was bearing down when the beat began and on whom: a threat, a demand, a deadline, a danger, an obstacle.
            verdict:
            - advanced: by the end of the beat that pressure was resolved or changed by something that holds, or something new and real took its place. A threat acted and its result landed (someone is hurt, caught, freed, cornered, robbed, or stopped by something real in the scene), a deadline ran out and what was promised happened, someone made a choice that commits them, or a new person, fact or event changed the situation. A danger only getting closer, louder or more menacing is not an advance, nor is a new detail of the room, nor a speech.
            - held: the pressure is restated, tightened or drawn out without anything landing: a threat approaches by a step, looms, readies, talks, circles, counts down or waits; the same demand or menace is made again in other words; a countdown goes on without reaching its end.
            - backed_off: a threat, demand, deadline or obstacle the story had set up is withdrawn, stopped just short, put off or undone without a real cause in the scene: someone hesitates, relents or changes their mind for no reason; a blow stops in mid-air; a jaw or muzzle at your throat does not close; a deadline is quietly extended or forgotten; a guard or a beast decides you are not worth it and steps aside; a conveniently timed arrival or interruption saves you.
            A player's character who does nothing, or cannot act, is the player's choice: the world still moves. Judge what the narrator did with it.
            changed: what is different once the beat is over, in a few words; empty when nothing is.
            stalling: for a beat that held or backed_off, quote the few words of the beat where it restates, draws out or withdraws the pressure. Quote exactly. Empty for an advanced beat.
            overriding: quote the few words of the beat, if any, where it decides for "you" beyond what the player's turn said: what you do, say, choose, think, remember or know, or words and names put in your mouth or your thoughts. Something done to you (you are grabbed, hit, dragged, you fall) is not that; neither is a sensation the moment causes (pain, cold, your heart pounding), nor the beat retelling the turn itself. Empty when there is none.
            landedOnYou: true when something the world did reached "you" in this beat: you are hurt, seized, caught, tied, robbed, forced somewhere, or a threat aimed at you was carried out. False when every threat aimed at you stops short of you, however close.
            """.trimIndent()

        val DESCRIPTIONS = mapOf(
            "Beats.beats" to "One entry for every beat asked about",
            "Beat.beat" to "The beat's number",
            "Beat.pressure" to "What was bearing down when the beat began, and on whom, in a few words",
            "Beat.verdict" to "advanced, held or backed_off",
            "Beat.changed" to "What is different after the beat, in a few words; empty when nothing is",
            "Beat.stalling" to "Exact short quotes where the beat restates, draws out or withdraws the pressure",
            "Beat.overriding" to "Exact short quotes where the beat decides what \"you\" do, say, choose or think",
            "Beat.landedOnYou" to "Whether something the world did reached \"you\" in this beat",
        )

        val EXAMPLE = JudgedBeats(
            listOf(
                BeatJudgement(
                    3,
                    "the prisoner reaching for you",
                    Momentum.Held,
                    "",
                    listOf("his hand inches closer"),
                    emptyList(),
                    landedOnYou = false,
                ),
                BeatJudgement(
                    4,
                    "the prisoner reaching for you",
                    Momentum.Advanced,
                    "he has you by the collar",
                    emptyList(),
                    emptyList(),
                    landedOnYou = true,
                ),
            ),
        )
    }
}
