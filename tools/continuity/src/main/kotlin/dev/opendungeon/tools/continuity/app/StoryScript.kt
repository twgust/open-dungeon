package dev.opendungeon.tools.continuity.app

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.tools.continuity.scenario.CastMember
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.TurnId

/**
 * A scenario as the app would store it: its people as characters with the same ids, and each turn as the
 * player's beat, when it has a line, then the narration's. Only what a player would see goes in: the sheets
 * and the words, never the scenario's record of who knows what.
 */
internal class StoryScript(val scenario: Scenario) {

    private val setup = StorySetup(
        protagonist = scenario.protagonist.character(),
        cast = scenario.cast.map { it.character() },
        premise = scenario.premise.takeIf(String::isNotBlank)?.let(Phrase::Own),
    )

    private val turnOf: Map<BeatId, TurnId> = scenario.turns.flatMap { turn ->
        listOf(narrationOf(turn.id) to turn.id, saidOf(turn.id) to turn.id)
    }.toMap()

    /** The narration of [turn] as a beat: the one the app's reader reads. */
    fun narrationOf(turn: TurnId): BeatId = BeatId(turn.value)

    /** The turn [beat] belongs to, or `null` for a beat this script did not make. */
    fun turnOf(beat: BeatId): TurnId? = turnOf[beat]

    /** The story as it stands once the turn at [index] has been played. */
    fun through(index: Int): Story = Story(
        id = StoryId(scenario.id),
        setup = setup,
        beats = scenario.turns.take(index + 1).withIndex().flatMap { (at, turn) ->
            listOfNotNull(
                turn.player?.let { Beat(saidOf(turn.id), Beat.Kind.Turn, it) },
                Beat(narrationOf(turn.id), if (at == 0) Beat.Kind.Opening else Beat.Kind.Narration, turn.narrationText),
            )
        },
        title = scenario.title,
    )

    private fun saidOf(turn: TurnId): BeatId = BeatId("${turn.value}$SAID")

    private fun CastMember.character(): Character = Character(id = CharacterId(id.value), name = name, role = sheet)

    private companion object {
        const val SAID = "/said"
    }
}
