package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CreationStep
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.StoryChoices

/**
 * The story so far, as every drafting prompt describes it to the model: the sentence, the player's
 * character and the limits. Only what the player chose goes in, so a prompt never invents a fact the
 * draft does not hold.
 */
internal class StoryBrief(private val sentences: SentenceBuilder) {

    fun of(choices: StoryChoices, withPremise: Boolean): String = buildString {
        append("Story: ")
        append(sentences.story(choices, before = CreationStep.Premise, ending = SentenceBuilder.Ending.Period).text)
        choices.protagonist?.let { you ->
            append("\n\nThe player's character, addressed as \"you\":")
            you.lines(withName = true).forEach { (label, text) -> append("\n- $label: $text") }
        }
        if (withPremise) choices.premise?.let { append("\n\nPremise: ${it.text}") }
        append("\n\nLimits:")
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
