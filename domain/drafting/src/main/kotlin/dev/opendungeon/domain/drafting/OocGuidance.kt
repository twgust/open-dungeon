package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Story

/**
 * What the player asks of one beat, as every request in play sends it: out of character, at the very end. A model
 * follows what comes last most, and the player's own story text, which sits there otherwise, is followed every time;
 * the same words tucked into the author's note or a side section were read as a hint and lost to whatever came after.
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
        is BeatAsk.Next -> ask.guide?.let { "$OPENING $it]" }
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

    private const val OPENING = "[OOC GUIDANCE, follow it in this reply:"
    private const val REJECTED = "The player turned down this version of the reply:"
    private const val FEEDBACK = "Their feedback on it:"
    private const val WRITE_ANOTHER = "Write a different one."
}
