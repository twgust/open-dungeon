package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * A story with its ledger, as of the same moment. The story's cast includes the people met in play, after those
 * the setup cast, so everyone the story has brought in can be shown and edited alike.
 */
public data class StoryLedger(
    val story: Story,
    val ledger: Ledger,
    /** Those of the cast that only the ledger brought in: met in play, with no card of their own yet. */
    val met: Set<CharacterId> = emptySet(),
) {
    /** The protagonist: the one the story calls "you". */
    val you: CharacterId get() = ledger.you
}

/** Follows a story's ledger as play and edits change it. */
public interface StoryLedgers {
    /** [story] with its ledger, after every change to either; `null` while the story is missing. */
    public operator fun invoke(story: StoryId): Flow<StoryLedger?>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultStoryLedgers(private val stories: StoryRepository, private val ledgers: LedgerRepository) :
    StoryLedgers {

    override fun invoke(story: StoryId): Flow<StoryLedger?> =
        combine(stories.observe(story), ledgers.log(story)) { read, log ->
            read?.let {
                val ledger = fold(it, log)
                val setup = it.setup.withNewcomers(ledger)
                val met = setup.cast.drop(it.setup.cast.size).mapTo(LinkedHashSet()) { person -> person.id }
                StoryLedger(it.copy(setup = setup), ledger, met)
            }
        }.distinctUntilChanged { old, new -> old?.story == new?.story && old?.ledger === new?.ledger }

    public companion object {
        /** Who "you" is in a story whose player never named their character. */
        public val NO_PROTAGONIST: CharacterId = CharacterId("you")

        /** [story]'s ledger from [log]: its creation facts first, then the log. */
        public fun fold(story: Story, log: List<LedgerOp>): Ledger {
            val you = story.setup.protagonist?.id ?: NO_PROTAGONIST
            return LedgerFold.fold(CreationFacts.of(story.setup, you) + log, story.beats.map { it.id }, you)
        }
    }
}
