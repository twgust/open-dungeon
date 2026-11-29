package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.ledger.StoryLedgers
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The scene a story stands in after its newest beat, as the player's character finds it: when it is, and who is
 * there with them. It is the scene the next turn is played in, the same one every voice in the next beat is written
 * from, so what the player is shown and what the story's people perceive never disagree.
 *
 * @property time when the scene is set, in the story's own words; `null` while the story never said.
 * @property cast everyone the story has brought in besides the player's character, whether there or not: the setup's
 *   people, then those met in play, each by what the story calls them. Anyone the story named a line for is here.
 * @property present who of [cast] is in the scene, in the cast's order.
 */
public data class Scene(val time: String?, val cast: List<ScenePerson>, val present: List<ScenePerson>) {
    /** Whether the story has told anything of the scene yet: when it is, or that anyone is there. */
    public val told: Boolean get() = time != null || present.isNotEmpty()

    /** Whether [who] is in the scene. */
    public operator fun contains(who: CharacterId): Boolean = present.any { it.id == who }

    /** What [who] is called, when the story has brought them in. */
    public fun nameOf(who: CharacterId): String? = cast.firstOrNull { it.id == who }?.name

    public companion object {
        /** A scene the story has told nothing of: nobody there and no time, with nobody brought in yet. */
        public val Untold: Scene = Scene(time = null, cast = emptyList(), present = emptyList())
    }
}

/** Someone in a story by [name]: theirs, or their role when the story never gave them one. */
public data class ScenePerson(val id: CharacterId, val name: String)

/** Follows the scene a story stands in as it is played, its ledger read, and its people changed. */
public interface FollowScene {
    /** [story]'s scene after every change to it or its ledger; [Scene.Untold] while the story is missing. */
    public operator fun invoke(story: StoryId): Flow<Scene>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultFollowScene(private val ledgers: StoryLedgers) : FollowScene {

    override fun invoke(story: StoryId): Flow<Scene> =
        ledgers(story).map { it?.scene() ?: Scene.Untold }.distinctUntilChanged()

    private fun StoryLedger.scene(): Scene {
        val cast = story.setup.cast.mapNotNull { person ->
            (person.name ?: person.role)?.let { ScenePerson(person.id, it) }
        }
        val beats = story.beats
        if (beats.isEmpty()) return Scene(time = null, cast = cast, present = emptyList())
        // Who is there comes from the witness the voices are written from, so the two can never disagree.
        val here = Witness(ledger, beats).presentAt(beats.lastIndex)
        val time = ledger.points.lastOrNull(ledger::wasRead)?.time?.label
        return Scene(time = time, cast = cast, present = cast.filter { it.id in here })
    }
}
