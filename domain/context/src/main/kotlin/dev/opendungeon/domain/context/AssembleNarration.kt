package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.Entry
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.Point
import dev.opendungeon.domain.ledger.asOf
import dev.opendungeon.domain.ledger.withNewcomers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.Story
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/** Builds what a narrator is given to write the next beat of a story. */
public interface AssembleNarration {
    /**
     * The context for writing the beat after [story]'s first [upTo] beats: all of them for the next beat, all but
     * the last to write the last one again. What the ledger read from later beats plays no part. A ledger that
     * cannot be read leaves only the setup and the window, which then reaches as far back as its budget allows.
     * The [budget] is the model's: see [ContextBudget.forModel].
     */
    public suspend operator fun invoke(
        story: Story,
        upTo: Int = story.beats.size,
        budget: ContextBudget = ContextBudget.Default,
    ): NarrationContext
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultAssembleNarration(private val ledgers: LedgerRepository) : AssembleNarration {

    override suspend fun invoke(story: Story, upTo: Int, budget: ContextBudget): NarrationContext {
        require(upTo in 1..story.beats.size) { "A story is told from its opening on" }
        val told = story.copy(beats = story.beats.take(upTo))
        val ledger = DefaultStoryLedgers.fold(told, ledgers.log(story.id).first())
        // Everyone the story has brought in so far, met in play or cast at the start, as they are now.
        val setup = told.setup.withNewcomers(ledger).asOf(ledger)
        val recent = Window.of(told.beats, ledger, budget.window)
        val memory = Recall(setup.people, setup.lore, ledger, recent, budget.memory).memory()
        return NarrationContext(
            setup = setup,
            recent = recent,
            earlierLeftOut = recent.size < told.beats.size,
            memory = memory.kept,
            memoryLeftOut = memory.leftOut,
            now = ledger.now.time,
        )
    }
}

/**
 * The beats told word for word: the last [RECENT] at least, reaching back to the first beat the ledger has not
 * read yet, since what that beat made true is nowhere else; a turn goes with the beat that answers it. The newest
 * beat always goes in, then older ones while they fit the budget's characters.
 */
internal object Window {
    /** Three exchanges of a turn and its answer: the scene at hand, the way the harness measured it. */
    const val RECENT: Int = 6

    fun of(beats: List<Beat>, ledger: Ledger, budget: Int = ContextBudget.Default.window): List<Beat> {
        val unread = beats.indices.firstOrNull { index ->
            beats[index].kind != Beat.Kind.Turn && !ledger.wasRead(ledger.points[index + 1])
        } ?: beats.size
        var from = minOf(unread, (beats.size - RECENT).coerceAtLeast(0))
        if (from > 0 && beats[from].kind != Beat.Kind.Turn && beats[from - 1].kind == Beat.Kind.Turn) from--
        var left = budget
        val kept = ArrayDeque<Beat>()
        for (index in beats.indices.reversed()) {
            val beat = beats[index]
            if (index < from || (kept.isNotEmpty() && beat.text.length > left)) break
            kept.addFirst(beat)
            left -= beat.text.length
        }
        return kept.toList()
    }
}

/**
 * The facts someone is given beside the beats they read: every fact so far that [knower] knows, held now or
 * replaced since as far as they know, except those [leaveOut] says are shown elsewhere, such as a property on a
 * card. What the knower has pinned is always kept, whatever it costs: the player asked for it to be there. When the
 * rest outgrow what is left of [budget] characters, those about the people in [scene] or the cards it names are
 * kept first, then the newest; the others are counted, not shown.
 *
 * The narrator's knower is the player's character, whose cards show every property that holds now.
 */
internal class Recall(
    private val people: List<Character>,
    private val lore: List<LoreCard>,
    private val ledger: Ledger,
    private val scene: List<Beat>,
    private val budget: Int = ContextBudget.Default.memory,
    private val knower: CharacterId = ledger.you,
    private val includeUnsure: Boolean = true,
    private val leaveOut: (Entry) -> Boolean = { it.fact.property != null && it.holdsAt(ledger.now) },
) {

    class Remembered(val kept: List<Memory>, val leftOut: Int)

    fun memory(): Remembered {
        val now = ledger.now
        val candidates = ledger.entries.filter { entry ->
            !leaveOut(entry) && ledger.knows(knower, entry.id, now, includeUnsure)
        }
        val words = scene.flatMapTo(HashSet()) { beat -> beat.text.lowercase().split(NON_LETTER) }
        val involved = involved(words)
        val named = lore.filter { it.name.namedIn(words) }.mapTo(HashSet()) { it.id }
        val pinned = ledger.pinned(knower)
        val chosen = HashSet<Entry>()
        var left = budget
        candidates.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Entry>> { (_, entry) -> entry.id in pinned }
                    .thenByDescending { (_, entry) ->
                        entry.fact.about.any(involved::contains) || entry.fact.concerns.any(named::contains)
                    }.thenByDescending { it.index },
            )
            .forEach { (_, entry) ->
                val cost = entry.fact.text.length + (entry.fact.property?.length ?: 0) + LINE_OVERHEAD
                if (entry.id in pinned || cost <= left) {
                    chosen += entry
                    left -= cost
                }
            }
        val kept = candidates.filter { it in chosen }.map { it.memory(now) }
        return Remembered(kept, candidates.size - kept.size)
    }

    /** Who is in the scene: present in one of its beats, or named in it, and always the knower. */
    private fun involved(words: Set<String>): Set<CharacterId> {
        val beats = scene.mapTo(HashSet()) { it.id }
        val present = ledger.points
            .filter { (it.moment as? Moment.At)?.beat in beats }
            .flatMapTo(HashSet()) { ledger.present(it) }
        val named = people.filter { it.name.orEmpty().namedIn(words) }.mapTo(HashSet()) { it.id }
        return present + named + ledger.you + knower
    }

    /** Whether a part of this name is among [words]. */
    private fun String.namedIn(words: Set<String>): Boolean =
        lowercase().split(NON_LETTER).any { it.length > 1 && it in words }

    /** As the knower holds it: replaced only once they learned what replaced it. */
    private fun Entry.memory(now: Point) = Memory(
        text = fact.text,
        about = fact.about,
        property = fact.property,
        since = since.toWhen(now),
        until = ledger.endFor(knower, this, now)?.toWhen(now),
        public = fact.audience == Audience.Public,
        concerns = fact.concerns,
        alsoKnownBy = if (fact.audience == Audience.Private) {
            ledger.knowers(fact.id).filter { it.at <= now && it.who != knower }.mapTo(HashSet()) { it.who }
        } else {
            null
        },
    )

    private fun Point.toWhen(now: Point): When = when (moment) {
        Moment.Start -> When.Start
        is Moment.At -> When.At(time, beatsAgo = now.order - order)
    }

    companion object {
        /** What a line costs beyond its words: its dates and marks. */
        private const val LINE_OVERHEAD = 40

        private val NON_LETTER = Regex("[^\\p{L}']+")
    }
}
