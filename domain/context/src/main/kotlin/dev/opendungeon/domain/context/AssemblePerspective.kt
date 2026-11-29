package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.CreationFacts
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.Entry
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.asOf
import dev.opendungeon.domain.ledger.withNewcomers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/** How many characters of story one person's [Perspective] holds: their latest [scenes] and their [knowledge]. */
public data class PerspectiveBudget(val scenes: Int, val knowledge: Int) {
    init {
        require(scenes > 0) { "Someone who speaks has seen at least the moment they speak in" }
        require(knowledge >= 0) { "knowledge must be >= 0, was $knowledge" }
    }

    public companion object {
        /**
         * Half the narrator's: one person's share of a scene is smaller than the whole of it, and a small prompt
         * written for one voice is what lets that voice be their own.
         */
        public val Default: PerspectiveBudget = PerspectiveBudget(scenes = 6_000, knowledge = 4_000)
    }
}

/** Builds what each person in a story perceives, for them to speak from. */
public interface AssemblePerspective {
    /**
     * Who besides the player's character is in the scene as the beat after [story]'s first [upTo] beats begins:
     * those of the latest beat, as [Witness.presentAt] works them out. People may come in as the beat goes on.
     */
    public suspend fun present(story: Story, upTo: Int = story.beats.size): Set<CharacterId>

    /**
     * What [speaker] draws on to speak in the beat after [story]'s first [upTo] beats, in a scene with [present]
     * people besides the player's character. What the ledger read from later beats plays no part, and nothing of
     * the beat being written is in it: whoever writes that beat knows what of it they perceived.
     */
    public suspend operator fun invoke(
        story: Story,
        speaker: Speaker,
        present: Set<CharacterId>,
        upTo: Int = story.beats.size,
        budget: PerspectiveBudget = PerspectiveBudget.Default,
    ): Perspective
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultAssemblePerspective(private val ledgers: LedgerRepository) : AssemblePerspective {

    override suspend fun present(story: Story, upTo: Int): Set<CharacterId> {
        val told = told(story, upTo)
        return Witness(fold(told), told.beats).presentAt(upTo - 1)
    }

    override suspend fun invoke(
        story: Story,
        speaker: Speaker,
        present: Set<CharacterId>,
        upTo: Int,
        budget: PerspectiveBudget,
    ): Perspective {
        val told = told(story, upTo)
        val ledger = fold(told)
        val setup = told.setup.withNewcomers(ledger).asOf(ledger)
        val self = setup.people.firstOrNull { Speaker.Person(it.id) == speaker } ?: stranger(speaker)
        val known = speaker is Speaker.Person && setup.people.any { it.id == self.id }
        val around = around(setup, ledger, self, present, known)
        val scenes = if (known) Scenes.of(Witness(ledger, told.beats), told.beats, self.id, budget.scenes) else null
        val shown = around.mapTo(HashSet()) { it.person.id } + self.id
        val secretFact = CreationFacts.secretId(self.id)
        val recall = Recall(
            people = setup.people,
            lore = setup.lore,
            ledger = ledger,
            scene = scenes?.beats.orEmpty(),
            budget = budget.knowledge,
            knower = self.id,
            includeUnsure = false,
            leaveOut = { entry -> entry.id == secretFact || entry.showsOn(shown, ledger) },
        ).memory()
        val heard = scenes?.kept.orEmpty().flatMap { scene -> scene.parts.map { it.text } }
        val knownLore = recall.kept.flatMapTo(HashSet()) { memory -> memory.concerns }
        return Perspective(
            speaker = speaker,
            self = self.copy(secret = Secret.None),
            secret = setup.people.firstOrNull { it.id == self.id }?.secret.asSecret(),
            world = Perspective.World(setup.genres, setup.tone, setup.setting, setup.limits),
            around = around,
            knowledge = recall.kept,
            knowledgeLeftOut = recall.leftOut,
            lore = setup.lore.filter { card -> card.id in knownLore || heard.any { card.name.namedIn(it) } },
            scenes = scenes?.kept.orEmpty(),
            earlierLeftOut = scenes?.earlierLeftOut ?: false,
            now = ledger.now.time,
            called = called(setup, scenes?.kept.orEmpty()),
        )
    }

    private fun called(setup: StorySetup, scenes: List<Perspective.Scene>): Map<CharacterId, String> {
        val speakers = scenes.flatMap { it.parts }.mapNotNull { (it.speaker as? Speaker.Person)?.id }.toSet()
        return setup.people.filter { it.id in speakers }
            .mapNotNull { person -> (person.name ?: person.role)?.let { person.id to it } }
            .toMap()
    }

    private fun told(story: Story, upTo: Int): Story {
        require(upTo in 1..story.beats.size) { "A story is told from its opening on" }
        return story.copy(beats = story.beats.take(upTo))
    }

    private suspend fun fold(told: Story): Ledger = DefaultStoryLedgers.fold(told, ledgers.log(told.id).first())

    /**
     * The player's character, then everyone else in the scene, as [self] sees them: name, role and looks, which
     * anyone in the room can see, and the properties of theirs [self] knows, as [self] knows them. Someone
     * [self] never met is seen only by what anyone could see.
     */
    private fun around(
        setup: StorySetup,
        ledger: Ledger,
        self: Character,
        present: Set<CharacterId>,
        known: Boolean,
    ): List<Perspective.Seen> {
        val there = listOf(ledger.you) + (present - ledger.you - self.id).sortedBy { id ->
            setup.people.indexOfFirst { it.id == id }
        }
        return there.mapNotNull { id ->
            val person = setup.people.firstOrNull { it.id == id } ?: return@mapNotNull null
            val properties = if (known) properties(ledger, self.id, id) else emptyList()
            val seen = Character(
                id = person.id,
                role = person.role,
                name = person.name,
                properties = properties,
                features = person.features,
            )
            Perspective.Seen(seen, isYou = id == ledger.you)
        }
    }

    /** The properties of [subject] that [observer] knows, each as the latest value they know of it. */
    private fun properties(ledger: Ledger, observer: CharacterId, subject: CharacterId): List<Property> = ledger.entries
        .filter { it.fact.property != null && subject in it.fact.about && ledger.knows(observer, it.id) }
        .filter { ledger.endFor(observer, it) == null }
        .mapNotNull { entry -> entry.fact.property?.let { Property(it, entry.fact.text) } }
        .distinctBy(Property::key)

    /** Whether this is a property that holds as far as anyone shown knows, and so is on a card in the prompt. */
    private fun Entry.showsOn(shown: Set<CharacterId>, ledger: Ledger): Boolean =
        fact.property != null && fact.about.any(shown::contains) && holdsAt(ledger.now)

    /** Someone the setup has no card for: by their name alone. */
    private fun stranger(speaker: Speaker): Character = when (speaker) {
        is Speaker.Person -> Character(speaker.id)
        is Speaker.Unnamed -> Character(CharacterId("unnamed:${speaker.name.lowercase()}"), name = speaker.name)
    }

    private fun Secret?.asSecret(): Perspective.Secret? = when (this) {
        null, Secret.None -> null
        is Secret.Known -> Perspective.Secret(text, sharedWithYou = true)
        is Secret.Sealed -> Perspective.Secret(text, sharedWithYou = false)
    }
}

/**
 * The latest beats someone perceived anything of, newest first while they fit [budget] characters of the parts they
 * perceived: the newest always goes in, at most [MOST] beats.
 */
internal class Scenes private constructor(
    val kept: List<Perspective.Scene>,
    val beats: List<Beat>,
    val earlierLeftOut: Boolean,
) {
    companion object {
        /** About four exchanges of theirs: enough to carry on a conversation, never a whole story. */
        const val MOST: Int = 8

        fun of(witness: Witness, beats: List<Beat>, who: CharacterId, budget: Int): Scenes {
            val perceived = beats.indices.reversed().mapNotNull { index ->
                witness.perceived(who, index).takeIf { it.isNotEmpty() }?.let { index to it }
            }
            var left = budget
            val kept = ArrayDeque<Pair<Int, Perspective.Scene>>()
            for ((index, parts) in perceived) {
                val size = parts.sumOf { it.text.length }
                if (kept.size == MOST || (kept.isNotEmpty() && size > left)) break
                val beat = beats[index]
                kept.addFirst(index to Perspective.Scene(beat.id, beat.kind, beat.mode, parts))
                left -= size
            }
            return Scenes(
                kept = kept.map { it.second },
                beats = kept.map { beats[it.first] },
                earlierLeftOut = kept.size < perceived.size,
            )
        }
    }
}

/** Whether a part of this name, two letters or more, is among the words of [text]. */
internal fun String.namedIn(text: String): Boolean {
    val words = text.lowercase().split(NON_LETTER).toHashSet()
    return lowercase().split(NON_LETTER).any { it.length > 1 && it in words }
}

private val NON_LETTER = Regex("[^\\p{L}']+")
