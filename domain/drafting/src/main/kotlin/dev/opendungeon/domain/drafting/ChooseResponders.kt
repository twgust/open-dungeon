package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryStyle
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** The moment a beat answers: what a choice of who speaks in it may go on. */
public data class BeatScene(
    /** The story, of which the first [upTo] beats are told so far. */
    val story: Story,
    val upTo: Int,
    /** Everyone in the story besides the player's character, people met in play included. */
    val people: List<Character>,
    /** Who of [people] is in the scene. */
    val present: Set<CharacterId>,
    /** Whom the narration handed the moment to, when it was narrated and named someone. */
    val cued: Speaker? = null,
)

/** Decides who speaks and acts in a beat, and in what order. */
public interface ChooseResponders {
    /**
     * Who answers [scene], first to speak first. Never the player's character, whose words are the player's own.
     * Empty when nobody is there to answer.
     */
    public operator fun invoke(scene: BeatScene): List<Speaker>
}

/**
 * Chooses from the scene alone, the way a reader would: whom the narration handed the moment to, then whom the
 * player's turn names, then whoever spoke last, then whoever else is there. How many answer follows how much the
 * player wants people to talk, and everyone the player named answers, up to [MOST].
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultChooseResponders : ChooseResponders {

    override fun invoke(scene: BeatScene): List<Speaker> {
        val there = scene.people.filter { it.id in scene.present }
        val turn = scene.story.beats.getOrNull(scene.upTo - 1)?.takeIf { it.kind == Beat.Kind.Turn }?.text
        val named = turn?.let { text -> there.filter { it.namedIn(text) } }.orEmpty().map { Speaker.Person(it.id) }
        val order = (listOfNotNull(scene.cued) + named + lastSpeakers(scene) + there.map { Speaker.Person(it.id) })
            .distinct()
        val most = maxOf(byDialogue(scene.story.style.dialogue), named.size).coerceAtMost(MOST)
        return order.take(most)
    }

    /** Everyone present who spoke in the beats so far, whoever spoke last first. */
    private fun lastSpeakers(scene: BeatScene): List<Speaker> =
        scene.story.beats.take(scene.upTo).asReversed().asSequence()
            .flatMap { beat -> beat.telling?.parts.orEmpty().asReversed() }
            .mapNotNull { it.speaker as? Speaker.Person }
            .filter { it.id in scene.present }
            .distinct()
            .toList()

    private fun byDialogue(dialogue: StoryStyle.Dialogue): Int = when (dialogue) {
        StoryStyle.Dialogue.Sparse, StoryStyle.Dialogue.Balanced -> 1
        StoryStyle.Dialogue.Rich -> 2
    }

    private companion object {
        /** A few people answering at once is an exchange; more is a crowd, and leaves each a line too short. */
        const val MOST = 3

        private val NON_WORD = Regex("""[^\p{L}\p{N}']+""")

        /** Whether [text] calls this person by a word of their name, or by their role. */
        fun Character.namedIn(text: String): Boolean {
            val words = text.lowercase().split(NON_WORD).toSet()
            val own = name?.lowercase()?.split(' ')?.filter { it.length > 1 }.orEmpty()
            return own.any { it in words } || role?.lowercase()?.let { it in text.lowercase() } == true
        }
    }
}
