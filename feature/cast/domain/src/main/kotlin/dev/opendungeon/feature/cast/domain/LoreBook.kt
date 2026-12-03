package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/**
 * The places, things, groups and lore a story keeps cards for, to change. The cards are the player's, written in
 * place. The people sheet lists them, see [CastBook.people]; a card is taken out with [Removals]. Changes do nothing
 * when what they name is gone.
 */
public interface LoreBook {
    /**
     * Writes a card of [kind] called [name], with [about] as the card's own words have it, its description and a line
     * of triggers: in place of the card [lore], or as a new card when [lore] is `null`. See [CardText.about]. Gives the
     * card's id; `null` when the name is blank or the story or card is gone.
     */
    public suspend fun putLore(
        story: StoryId,
        lore: LoreId?,
        kind: LoreKind,
        name: String,
        about: String,
    ): Outcome<LoreId?, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultLoreBook(private val stories: StoryRepository, private val ids: IdGenerator) : LoreBook {

    override suspend fun putLore(
        story: StoryId,
        lore: LoreId?,
        kind: LoreKind,
        name: String,
        about: String,
    ): Outcome<LoreId?, StorageError> {
        val read = stories.observe(story).first() ?: return Outcome.Success(null)
        if (lore != null && read.setup.lore.none { it.id == lore }) return Outcome.Success(null)
        val card = CardText.lore(lore ?: LoreId(ids.next()), kind, name, about) ?: return Outcome.Success(null)
        return stories.putLore(story, card).map { card.id }
    }
}
