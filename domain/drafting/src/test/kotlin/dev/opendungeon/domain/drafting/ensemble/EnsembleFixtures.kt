package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import kotlin.random.Random

internal val gus =
    Character(CharacterId("gus"), name = "Gus", role = "player character", features = listOf(Feature("Blond.")))
internal val skippa = Character(
    CharacterId("skippa"),
    name = "Skippa",
    role = "rabbit hybrid",
    features = listOf(Feature("Knee-high, one floppy ear.")),
    wants = "a sister",
    secret = Secret.Sealed("She chewed the box open herself last night."),
)
internal val biscuit = Character(CharacterId("biscuit"), name = "Biscuit", role = "the neighbour's dog")
internal val skippaMoves = Actor.Person(skippa.id)
internal val biscuitMoves = Actor.Person(biscuit.id)

internal fun ensembleStory(vararg beats: Beat): Story = Story(
    id = StoryId("story-e"),
    setup = StorySetup(essentials = "A new house in Elm Hollow.", protagonist = gus, cast = listOf(skippa, biscuit)),
    beats = listOf(Beat(BeatId("open"), Beat.Kind.Opening, "Skippa lies on the cold kitchen floor.")) + beats,
    style = StoryStyle(staging = Staging.Ensemble),
)

private var next = 0

internal fun move(by: Actor, act: Act, text: String, scene: Set<CharacterId> = setOf(skippa.id)): Beat = Beat(
    BeatId("m${++next}"),
    if (by == Actor.Player) Beat.Kind.Turn else Beat.Kind.Narration,
    text,
    mode = if (by == Actor.Player && act == Act.Say) TurnMode.Say else TurnMode.Do,
    cue = Cue(by, act, scene),
)

/** Chance as a seeded random gives it, so a run can be repeated. */
internal fun seeded(seed: Int): Chance {
    val random = Random(seed)
    return Chance { random.nextInt(it) }
}
