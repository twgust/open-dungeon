package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.withNewcomers
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

/**
 * Where a story stood when the player left it, built from its ledger without asking a model: when it was, who was
 * there, and what the latest beats established that still holds.
 */
public data class Recap(
    /** How long the story has gone unplayed. */
    val awayFor: Duration,
    /** When the last scene the ledger read is set, as the story put it; `null` while it never said. */
    val time: String?,
    /** Who was there besides the player's character, by name. */
    val present: List<String>,
    /** What the latest beats established that the player's character knows and still holds, oldest first. */
    val lately: List<String>,
)

/** A recap for a story opened after a break, so the player picks up where they were. */
public interface RecapStory {
    /**
     * [story]'s recap, when it was last played at least [RECAP_AFTER] ago and its ledger has anything to tell;
     * `null` otherwise. Reading never fails play: a story whose ledger cannot be read gets no recap.
     */
    public suspend operator fun invoke(story: Story): Recap?

    public companion object {
        /** A break long enough that the story may have slipped the player's mind: overnight, or since the morning. */
        public val RECAP_AFTER: Duration = 6.hours

        /** How many facts a recap names at most: a glance, not a summary. */
        public const val LATELY: Int = 4
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultRecapStory(
    private val stories: StoryRepository,
    private val ledgers: LedgerRepository,
    private val assemble: AssembleNarration,
    private val clock: Clock,
) : RecapStory {

    override suspend fun invoke(story: Story): Recap? {
        val playedAt = stories.stories.first().firstOrNull { it.id == story.id }?.playedAt ?: return null
        val awayFor = clock.now() - playedAt
        if (awayFor < RecapStory.RECAP_AFTER) return null
        val ledger = DefaultStoryLedgers.fold(story, ledgers.log(story.id).first())
        val scene = ledger.points.lastOrNull(ledger::wasRead)
        val names = story.setup.withNewcomers(ledger).people.associate { it.id to it.name }
        val present = scene?.let(ledger::present).orEmpty()
            .filter { it != ledger.you }
            .mapNotNull(names::get)
            .sorted()
        val context = assemble(story)
        val lately = context.memory
            .filter { it.until == null && it.since is When.At }
            .takeLast(RecapStory.LATELY)
            .map { it.line(names) }
        if (scene?.time == null && present.isEmpty() && lately.isEmpty()) return null
        return Recap(awayFor = awayFor, time = scene?.time?.label, present = present, lately = lately)
    }

    /** "Saga — Age: seventeen" for a property, the fact's own words otherwise. */
    private fun Memory.line(names: Map<CharacterId, String?>): String {
        val label = property ?: return text
        val whose = about.mapNotNull { names[it] }.joinToString(" and ")
        return if (whose.isEmpty()) "$label: $text" else "$whose — $label: $text"
    }
}
