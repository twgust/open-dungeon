package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.ledger.StoryLedgers
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/**
 * The places, things, groups and lore a story keeps cards for, to change. The cards are the player's, written in
 * place; what is true of them goes into the ledger, where the story's own reading of them goes too. The people
 * sheet lists them, see [CastBook.people]; a fact of theirs is taken back with [CastBook.retract]. Changes do
 * nothing when what they name is gone.
 */
public interface LoreBook {
    /**
     * Writes a card of [kind] called [name], described as [description]: in place of the card [lore], or as a new
     * card when [lore] is `null`. Gives the card's id; `null` when the name is blank or the story or card is gone.
     */
    public suspend fun putLore(
        story: StoryId,
        lore: LoreId?,
        kind: LoreKind,
        name: String,
        description: String,
    ): Outcome<LoreId?, StorageError>

    /** Takes the card [lore] off the story. What the ledger holds of it stays the story's record. */
    public suspend fun removeLore(story: StoryId, lore: LoreId): Outcome<Unit, StorageError>

    /**
     * Records [text] as true of the card [lore], known to the player's character. Fixing the record makes it so from
     * the start; from now on, it begins at the story's latest beat.
     */
    public suspend fun noteLore(story: StoryId, lore: LoreId, text: String, verb: Verb): Outcome<Unit, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultLoreBook(
    private val ledgers: StoryLedgers,
    private val logs: LedgerRepository,
    private val stories: StoryRepository,
    private val ids: IdGenerator,
) : LoreBook {

    override suspend fun putLore(
        story: StoryId,
        lore: LoreId?,
        kind: LoreKind,
        name: String,
        description: String,
    ): Outcome<LoreId?, StorageError> {
        val read = current(story) ?: return Outcome.Success(null)
        if (lore != null && read.story.setup.lore.none { it.id == lore }) return Outcome.Success(null)
        val card = LoreCard.of(lore ?: LoreId(ids.next()), kind, name, description) ?: return Outcome.Success(null)
        return stories.putLore(story, card).map { card.id }
    }

    override suspend fun removeLore(story: StoryId, lore: LoreId): Outcome<Unit, StorageError> =
        stories.removeLore(story, lore)

    override suspend fun noteLore(story: StoryId, lore: LoreId, text: String, verb: Verb): Outcome<Unit, StorageError> {
        val claim = text.trim().takeIf(String::isNotEmpty) ?: return done
        val read = current(story) ?: return done
        if (read.story.setup.lore.none { it.id == lore }) return done
        val since = if (verb == Verb.FixTheRecord) Moment.Start else read.ledger.now.moment
        val fact = Fact(FactId(ids.next()), claim, since = since, concerns = setOf(lore))
        val how = if (since == Moment.Start) How.FromTheStart else How.Witnessed
        val known = Perception(PerceptionId(ids.next()), fact.id, read.you, since, how)
        val ops = listOf(
            LedgerOp.Establish(OpId(ids.next()), Source.Player, fact),
            LedgerOp.Perceive(OpId(ids.next()), Source.Player, known),
        )
        return logs.append(story, ops)
    }

    private suspend fun current(story: StoryId): StoryLedger? = ledgers(story).first()

    private companion object {
        val done: Outcome<Unit, StorageError> = Outcome.Success(Unit)
    }
}
