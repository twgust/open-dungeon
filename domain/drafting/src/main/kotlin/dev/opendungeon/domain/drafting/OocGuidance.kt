package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Story

/**
 * The player's direction, as every request in play sends it: out of character, in the story where the player gave it,
 * as a note they typed into a turn would be. A model follows what comes last most, so the beat being written has it at
 * the very end of its request; every beat after still reads it in the story, before the beat written under it. A
 * direction sent once and then dropped was lost by the next beat, where the same words typed into the story kept
 * steering it for as long as they were in the window, and the model could see why the story had turned.
 *
 * Writing a beat again shows the version the player turned down, with their feedback right under it: what they want
 * different only means something beside what it is different from, and without it a model may write the same again.
 */
internal object OocGuidance {

    /**
     * The request's last part for [ask], the beat after [story]'s first [upTo] beats, or `null` when the player asked
     * nothing of it.
     */
    fun of(story: Story, upTo: Int, ask: BeatAsk): String? = when (ask) {
        is BeatAsk.Next -> ask.guide?.let(::note)
        is BeatAsk.Again -> {
            val rejected = story.beats.getOrNull(upTo)?.text
            listOfNotNull(
                rejected?.let { "$REJECTED\n$it" },
                when {
                    rejected == null -> ask.reason
                    ask.reason != null -> "$FEEDBACK ${ask.reason}"
                    else -> WRITE_ANOTHER
                },
                ask.guide,
            ).takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$OPENING\n", postfix = "]")
        }
    }

    /**
     * [beats] as [render] writes each, the direction a beat was written under put before it. Beats written one after
     * another under the same direction, such as the moves of one turn, were given it once: it is sent before the first.
     */
    fun inPlace(beats: List<Beat>, render: (Beat) -> String): List<String> = beats.mapIndexed { index, beat ->
        val guide = beat.guide?.takeIf { it != beats.getOrNull(index - 1)?.guide }
        guide?.let { "${note(it)}\n\n${render(beat)}" } ?: render(beat)
    }

    private fun note(guide: String): String = "$OPENING $guide]"

    private const val OPENING = "[OOC GUIDANCE:"
    private const val REJECTED = "The player turned down this version of the reply:"
    private const val FEEDBACK = "Their feedback on it:"
    private const val WRITE_ANOTHER = "Write a different one."
}
