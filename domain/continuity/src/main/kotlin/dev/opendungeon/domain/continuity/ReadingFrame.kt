package dev.opendungeon.domain.continuity

import dev.opendungeon.domain.ledger.Entry
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.Point
import dev.opendungeon.domain.ledger.withNewcomers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.Telling

/**
 * One beat as a reader sees it: the words to read, the ledger as it stood just before them, and short handles
 * for the people, lore cards and facts it may name, so a model never copies a long id. The same frame turns the answer
 * back into ids, so a handle means one thing from the prompt to the ops.
 */
internal class ReadingFrame(val story: Story, val ledger: Ledger, val beat: BeatId, shownLimit: Int = SHOWN) {

    private val index = story.beats.indexOfFirst { it.id == beat }

    init {
        require(index >= 0) { "$beat is not in the story" }
        require(story.beats[index].kind != Beat.Kind.Turn) { "Only a beat a model wrote is read" }
    }

    val you: CharacterId = ledger.you

    /** The player's turn this beat answers, if it answers one. */
    val turn: Beat? = story.beats.getOrNull(index - 1)?.takeIf { it.kind == Beat.Kind.Turn }

    val narration: String = story.beats[index].text

    /** How the beat was told, part by part, when whatever wrote it recorded that: who perceived each part, who spoke. */
    val telling: Telling? = story.beats[index].telling

    /** Everyone with a card or met in play who speaks or acts in a part of their own: they were surely there. */
    val speakers: Set<CharacterId> =
        telling?.speakers.orEmpty().filterIsInstance<Speaker.Person>().mapTo(HashSet()) { it.id }

    val number: Int = story.beats.take(index + 1).count { it.kind != Beat.Kind.Turn }

    /** The point just before this beat: what the ledger held as it was written. */
    val before: Point = ledger.points[index]

    /** The model's beat before this one, whose scene this one carries on from, if any. */
    val lastScene: Point? = story.beats.take(index).lastOrNull { it.kind != Beat.Kind.Turn }
        ?.let { ledger.point(Moment.At(it.id)) }

    /**
     * The cast by handle, "c1" onward: those the setup cast, in its order, then those met in play before this
     * beat, in the order they came.
     */
    val cast: Map<String, Character> = story.setup.withNewcomers(ledger, before).cast.withIndex()
        .associate { (i, person) -> "c${i + 1}" to person }

    /** The story's lore cards by handle, "l1" onward, in the order the player added them. */
    val lore: Map<String, LoreCard> = story.setup.lore.withIndex().associate { (i, card) -> "l${i + 1}" to card }

    private val loreHandles: Map<LoreId, String> = lore.entries.associate { (handle, card) -> card.id to handle }

    /** The handle of the card [lore], or `null` when the story keeps no such card. */
    fun handle(lore: LoreId): String? = loreHandles[lore]

    /** The card [handle] names, or `null` when it names none. */
    fun loreCard(handle: String): LoreId? = lore[handle.trim().removeSurrounding("[", "]").lowercase()]?.id

    private val handleOf: Map<CharacterId, String> = cast.entries.associate { (handle, person) -> person.id to handle }

    /** The handle of [who] in this frame: "you", a cast handle, or `null` for someone the story does not cast. */
    fun handle(who: CharacterId): String? = if (who == you) YOU else handleOf[who]

    /** Who [handle] names, or `null` when it names no one. */
    fun person(handle: String): CharacterId? {
        val key = handle.trim().removeSurrounding("[", "]").lowercase()
        return if (key == YOU) you else cast[key]?.id
    }

    /** The person in the story called [name], whatever its case, the protagonist included, or `null`. */
    fun named(name: String): CharacterId? {
        val key = name.trim().lowercase()
        if (story.setup.protagonist?.name?.trim()?.lowercase() == key) return you
        return cast.values.firstOrNull { it.name?.trim()?.lowercase() == key }?.id
    }

    /** Someone the ledger met in play under [name] at any beat, whatever its case, or `null`. */
    fun metAnywhere(name: String): CharacterId? {
        val key = name.trim().lowercase()
        return ledger.newcomers.firstOrNull { it.name?.trim()?.lowercase() == key }?.id
    }

    /** The properties of [who] as they stood before this beat. */
    fun properties(who: CharacterId): List<Entry> = ledger.properties(who, before)

    private val holdingFacts: List<Entry>
        get() = ledger.entries.filter { it.fact.property == null && it.holdsAt(before) }

    /** How many facts that are not properties hold before this beat, shown or not. */
    val holding: Int get() = holdingFacts.size

    /**
     * The facts that are not properties, still holding before this beat, that bear most on it, by handle
     * "f1" onward in the order they were written. A property is shown with its owner instead.
     */
    val shown: Map<String, Entry> = run {
        val words = listOfNotNull(turn?.text, narration).flatMap { it.lowercase().split(NON_LETTER) }.toSet()
        val present = lastScene?.let(ledger::present).orEmpty()
        val involved = cast.values
            .filter { person -> person.id in present || person.handles().any(words::contains) }
            .mapTo(HashSet()) { it.id }
        val named = lore.values.filter { card -> card.handles().any(words::contains) }.mapTo(HashSet()) { it.id }
        holdingFacts.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Entry>> { (_, entry) -> entry.bearing(involved, named) }
                    .thenByDescending { it.index },
            )
            .take(shownLimit)
            .sortedBy { it.index }
            .withIndex()
            .associate { (i, entry) -> "f${i + 1}" to entry.value }
    }

    private val factHandles: Map<FactId, String> = shown.entries.associate { (handle, entry) -> entry.id to handle }

    fun handle(fact: FactId): String? = factHandles[fact]

    /** The fact [handle] names among those shown, or `null`. */
    fun fact(handle: String): Entry? = shown[handle.trim().removeSurrounding("[", "]").lowercase()]

    /** How many of those in the scene or named it is about or known to, and how many of the cards named it concerns. */
    private fun Entry.bearing(involved: Set<CharacterId>, named: Set<LoreId>): Int =
        involved.count { who -> who in fact.about || ledger.knows(who, id, before, includeUnsure = true) } +
            fact.concerns.count(named::contains)

    /** The words a text names someone by: each part of their name, long enough not to be a common word. */
    private fun Character.handles(): List<String> = name.orEmpty().words()

    /** The words a text names a card by, as for a person. */
    private fun LoreCard.handles(): List<String> = name.words()

    private fun String.words(): List<String> = lowercase().split(NON_LETTER).filter { it.length >= MIN_HANDLE }

    companion object {
        const val YOU: String = "you"

        /** Enough for a scene's worth of facts, small enough that a read stays a couple of thousand tokens. */
        const val SHOWN: Int = 40

        private const val MIN_HANDLE = 3
        private val NON_LETTER = Regex("""[^\p{L}]+""")
    }
}
