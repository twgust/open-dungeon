package dev.opendungeon.domain.drafting

/**
 * What the player asks of one beat, as every request in play sends it: out of character, at the very end. A model
 * follows what comes last most, and the player's own story text, which sits there otherwise, is followed every time;
 * the same words tucked into the author's note or a side section were read as a hint and lost to whatever came after.
 */
internal object OocGuidance {

    /** [ask]'s direction as the request's last line, or `null` when the player gave none. */
    fun of(ask: BeatAsk): String? = ask.direction?.let { "[OOC GUIDANCE, follow it in this reply: $it]" }
}
