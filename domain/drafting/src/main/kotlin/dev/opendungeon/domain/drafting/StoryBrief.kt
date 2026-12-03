package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.StoryChoices

/**
 * The story as every drafting prompt describes it to the model: its plot essentials, the player's character and the
 * limits. Only what the player set up goes in, so a prompt never invents a fact the story does not hold.
 */
internal object StoryBrief {

    fun of(choices: StoryChoices): String = buildString {
        if (choices.essentials.isNotEmpty()) append("Plot essentials:\n").append(choices.essentials).append("\n\n")
        choices.protagonist?.let { you ->
            append("The player's character, addressed as \"you\":")
            you.lines(withName = true).forEach { (label, text) -> append("\n- $label: $text") }
            append("\n\n")
        }
        append("Limits:")
        LimitsInstructions.of(choices.limits).forEach { append("\n- $it") }
    }
}

/** "Maren Kask, reliquary keeper", or whichever of the two is known. */
internal fun Character.tag(): String? = listOfNotNull(name, role).joinToString(", ").ifEmpty { null }

/**
 * Everything the player can see of a person, as story prompts list them. Their secret stays out: the
 * player reads what the model writes, and a secret in the prompt is one the prose can give away.
 */
internal fun Character.sheet(): String = buildString {
    append(tag() ?: SOMEONE)
    lines(withName = false).forEach { (label, text) -> append("\n  - $label: $text") }
}

private const val SOMEONE = "Someone"

/**
 * A person's card as labelled lines, in the order a sheet reads: who they are, what is true of them under
 * their own labels, how they look and sound, then what drives them. [withName] puts their role and name first,
 * which a [sheet] gives in its [tag] instead. Their secret is never among them.
 */
internal fun Character.lines(withName: Boolean): List<Pair<String, String>> = buildList {
    fun line(label: String, text: String?) {
        text?.takeIf(String::isNotBlank)?.let { add(label to it) }
    }

    fun line(label: String, items: List<String>, separator: String) {
        line(label, items.takeIf { it.isNotEmpty() }?.joinToString(separator))
    }
    if (withName) {
        line("Role", role)
        line("Name", name)
    }
    properties.forEach { line(it.label, it.value) }
    line("Looks", features.map { it.text }, separator = "; ")
    line("Personality", personality, separator = ", ")
    line("Speech", voice.style)
    line("Says", voice.examples, separator = " / ")
    line("Verbal tics", voice.tics, separator = ", ")
    line("Never says", voice.neverSays, separator = ", ")
    line("Wants", wants)
    line("Flaw", flaw)
    line("Habit", habits.map(Habit::toString), separator = "; ")
    line("Good at", goodAt)
}
