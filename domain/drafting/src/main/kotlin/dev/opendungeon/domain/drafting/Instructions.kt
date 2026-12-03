package dev.opendungeon.domain.drafting

/**
 * The player's AI instructions, as every prompt that writes the story carries them: after the app's own system
 * instructions, which say how a beat is marked and answered, so the player's say how it is written.
 */
internal object Instructions {

    /** [system] followed by the player's [instructions], or [system] alone when they gave none. */
    fun after(system: String, instructions: String): String =
        if (instructions.isBlank()) system else "$system\n\n$HEADING\n${instructions.trim()}"

    const val HEADING = "The author's instructions for how this story is written:"
}
