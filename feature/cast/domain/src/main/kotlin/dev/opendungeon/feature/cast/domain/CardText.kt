package dev.opendungeon.feature.cast.domain

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Voice

/**
 * A card as the edit form holds it: one text per field, lists one item per line. Kept apart from [Character]
 * so a field being typed reads back exactly as typed, and only saving decides what the words mean.
 */
public data class CardText(
    val name: String = "",
    val role: String = "",
    val personality: String = "",
    val wants: String = "",
    val flaw: String = "",
    val goodAt: String = "",
    val speech: String = "",
    /** One line they would say per line. */
    val says: String = "",
    val tics: String = "",
    val neverSays: String = "",
    /** One habit per line, what sets it off after a dash: "counts the coins twice — when she is lying". */
    val habits: String = "",
    /** One thing about how they look per line; a line starting with "!" is always in mind. */
    val looks: String = "",
) {
    /**
     * [card] with these texts written over it: blank fields clear, lists split by line (personality by comma),
     * blank items dropped. Its id, properties and secret stay as they were.
     */
    public fun applyTo(card: Character): Character = card.copy(
        name = name.clean(),
        role = role.clean(),
        personality = personality.split(',').mapNotNull { it.clean() },
        wants = wants.clean(),
        flaw = flaw.clean(),
        goodAt = goodAt.clean(),
        voice = Voice(
            style = speech.clean(),
            examples = says.items(),
            tics = tics.split(',', '\n').mapNotNull { it.clean() },
            neverSays = neverSays.split(',', '\n').mapNotNull { it.clean() },
        ),
        habits = habits.items().map(::habitOf),
        features = looks.items().mapNotNull { line ->
            line.removePrefix(PIN).clean()?.let { Feature(it, pinned = line.startsWith(PIN)) }
        },
    )

    public companion object {
        /** The form filled from [card], so saving it unchanged changes nothing. */
        public fun of(card: Character): CardText = CardText(
            name = card.name.orEmpty(),
            role = card.role.orEmpty(),
            personality = card.personality.joinToString(", "),
            wants = card.wants.orEmpty(),
            flaw = card.flaw.orEmpty(),
            goodAt = card.goodAt.orEmpty(),
            speech = card.voice.style.orEmpty(),
            says = card.voice.examples.joinToString("\n"),
            tics = card.voice.tics.joinToString(", "),
            neverSays = card.voice.neverSays.joinToString(", "),
            habits = card.habits.joinToString("\n") { habit ->
                listOfNotNull(habit.behaviour, habit.trigger?.let { "— $it" }).joinToString(" ")
            },
            looks = card.features.joinToString("\n") { if (it.pinned) "$PIN ${it.text}" else it.text },
        )

        private const val PIN = "!"

        private val TRIGGER = Regex("""\s+(?:—|-|–)\s+""")
    }

    private fun habitOf(line: String): Habit {
        val parts = line.split(TRIGGER, limit = 2)
        return Habit(parts.first().trim(), parts.getOrNull(1)?.clean())
    }

    private fun String.items(): List<String> = lines().mapNotNull { it.clean() }

    private fun String.clean(): String? = trim().takeIf(String::isNotEmpty)
}
