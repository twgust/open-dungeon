package dev.opendungeon.domain.drafting.author

import dev.opendungeon.domain.drafting.ensemble.Chance

internal fun person(name: String, recent: Boolean = false) = PersonPayload(
    name = name,
    whereabouts = "Next door",
    wants = "Quiet",
    knowsOfYou = "Nothing",
    doing = "Pruning roses",
    recent = recent,
)

internal fun thread(tension: String, recent: Boolean = false) =
    ThreadPayload(tension = tension, playerStance = "Ignored it", recent = recent)

internal fun detail(text: String, recent: Boolean = false) = DetailPayload(detail = text, recent = recent)

internal fun situation(
    people: List<PersonPayload> = emptyList(),
    threads: List<ThreadPayload> = emptyList(),
    planted: List<DetailPayload> = emptyList(),
) = SituationPayload(
    you = "In the kitchen",
    people = people,
    threads = threads,
    planted = planted,
    attempt = "Make coffee",
    expected = listOf("A knock at the door"),
)

internal fun idea(happens: String) = IdeaPayload(
    answer = "The coffee brews.",
    happens = happens,
    because = "It was set up.",
    actors = "Nobody.",
    perceived = "The smell.",
    unsaid = "Why.",
)

internal fun verdict(
    idea: Int,
    surprise: Int = 3,
    hindsight: Int = 3,
    grounded: Boolean = true,
    inCharacter: Boolean = true,
    leavesYouFree: Boolean = true,
) = VerdictPayload(idea, "checked", grounded, inCharacter, leavesYouFree, surprise, hindsight)

/** Chance that answers each roll with the next of [rolls], in order. */
internal fun rolls(vararg rolls: Int): Chance {
    val queue = ArrayDeque(rolls.toList())
    return Chance { bound ->
        val roll = checkNotNull(queue.removeFirstOrNull()) { "No roll left" }
        check(roll in 0 until bound) { "Roll $roll is not below $bound" }
        roll
    }
}
