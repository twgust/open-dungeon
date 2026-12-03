package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.StoryChoices

/**
 * The story as every narrator prompt describes it to the model, part by part as the player set it up: the plot
 * essentials, the player's character, every other person, every lore card, and the limits. Each card goes in whole,
 * its secret included: one narrator writes everything, so it reads everything the player wrote.
 */
internal object StoryBrief {

    fun of(choices: StoryChoices): String = buildString {
        if (choices.essentials.isNotEmpty()) append("Plot essentials:\n").append(choices.essentials).append("\n\n")
        choices.protagonist?.let { you ->
            append("The player's character, addressed as \"you\":")
            you.lines(withName = true).forEach { (label, text) -> append("\n- $label: $text") }
            append("\n\n")
        }
        val people = choices.castInStory
        if (people.isNotEmpty()) {
            append("People in the story:")
            people.forEach { append("\n- ").append(it.sheet()) }
            append("\n\n")
        }
        LoreLines.of(choices.lore)?.let { append(it).append("\n\n") }
        append("Limits:")
        LimitsInstructions.of(choices.limits).forEach { append("\n- $it") }
    }
}

/** "Maren Kask, reliquary keeper", or whichever of the two is known. */
internal fun Character.tag(): String? = listOfNotNull(name, role).joinToString(", ").ifEmpty { null }

/**
 * A person's whole card, as story prompts list them, their secret included.
 */
internal fun Character.sheet(): String = buildString {
    append(tag() ?: SOMEONE)
    lines(withName = false).forEach { (label, text) -> append("\n  - $label: $text") }
}

private const val SOMEONE = "Someone"

/**
 * A person's card as labelled lines, in the order a sheet reads: who they are, what is true of them under
 * their own labels, how they look and sound, what drives them, then their secret. [withName] puts their role and name
 * first, which a [sheet] gives in its [tag] instead.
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
    line("Secret", secret.text)
}

private val Secret.text: String?
    get() = when (this) {
        Secret.None -> null
        is Secret.Known -> text
        is Secret.Sealed -> text
    }
