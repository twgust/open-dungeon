package dev.opendungeon.domain.story

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

/**
 * Where stories live once they begin.
 *
 * A story's title and model are written apart from its play: [save] never writes them, and only [rename],
 * [nameIfUntitled] and [setModel] do, so a screen holding an older copy of a story can never undo a name or a
 * model chosen meanwhile.
 *
 * Storage failures are expected, if rare, and come back as [StorageError]; nothing here throws them.
 */
@Suppress("TooManyFunctions") // Each verb writes one part apart, so no save can undo another.
public interface StoryRepository {
    /** The story with [id], or `null` when there is none or it is in the trash. */
    public suspend fun story(id: StoryId): Outcome<Story?, StorageError>

    /**
     * Every story but those in the trash, the one played last first. Follows every change. A database that cannot be read offers
     * no stories, rather than fail whoever follows it.
     */
    public val stories: Flow<List<StorySummary>>

    /**
     * The story with [id] after every change to it, or `null` while there is none or it is in the trash. A
     * database that cannot be read offers `null`, rather than fail whoever follows it.
     */
    public fun observe(id: StoryId): Flow<Story?>

    /** Writes [story] and removes the draft it began from, in one go, so a begun story is never both. */
    public suspend fun begin(story: Story, from: DraftId): Outcome<Unit, StorageError>

    /**
     * Writes [story] whole, as last played at [playedAt], unless a story with its id is stored, in the trash or not:
     * a story brought back from a backup never overwrites one the phone still has. Gives whether it was written.
     */
    public suspend fun bring(story: Story, playedAt: Instant): Outcome<Boolean, StorageError>

    /**
     * Writes [story] whole, as last played at [playedAt], in place of the story with its id, in the trash or not, which
     * comes out of the trash. Everything that story held goes, its ledger log included: the caller writes the log that
     * belongs with [story] after. For a story brought from elsewhere that is newer than the phone's.
     */
    public suspend fun overwrite(story: Story, playedAt: Instant): Outcome<Unit, StorageError>

    /**
     * Writes [story]'s beats, guide and unsent text. Its setup is fixed once it begins, and its title is
     * written apart, so neither is written again. A story that is no longer stored is not brought back.
     */
    public suspend fun save(story: Story): Outcome<Unit, StorageError>

    /**
     * Writes [card] in place of the card of the person with its id: everything an author writes about them.
     * How they started, their properties and their secret, stays as the story began: the ledger owns it now.
     * Does nothing when the story has no such person.
     */
    public suspend fun updateCard(story: StoryId, card: Character): Outcome<Unit, StorageError>

    /**
     * Adds [card] at the end of the story's cast: someone met in play whom the player now keeps, or someone the
     * player brings in. They did not start with the story, so no properties or secret are written; what the story
     * makes true of them is the ledger's. Does nothing when the story already has a person with that id.
     */
    public suspend fun addPerson(story: StoryId, card: Character): Outcome<Unit, StorageError>

    /**
     * Writes [card] in place of the story's lore card with its id, or, when there is none, adds it just before the
     * card [before], or after the others when [before] is `null` or not there: a card put back after its removal
     * takes its old place. Its facts are the ledger's, so nothing the story made true of it is touched.
     */
    public suspend fun putLore(story: StoryId, card: LoreCard, before: LoreId? = null): Outcome<Unit, StorageError>

    /**
     * Removes the lore card [lore]. Facts that concern it stay in the ledger, where they are still the story's
     * record; nothing names the card any more. Does nothing when there is no such card.
     */
    public suspend fun removeLore(story: StoryId, lore: LoreId): Outcome<Unit, StorageError>

    /** Calls the story [title], whatever it was called. Does not change when it was last played. */
    public suspend fun rename(id: StoryId, title: String): Outcome<Unit, StorageError>

    /** Calls the story [title] only if it has no title yet, so a name the player gave is never replaced. */
    public suspend fun nameIfUntitled(id: StoryId, title: String): Outcome<Unit, StorageError>

    /** Writes the story with [model] from now on, or, for `null`, with the model chosen for every story. */
    public suspend fun setModel(id: StoryId, model: ModelId?): Outcome<Unit, StorageError>

    /**
     * Puts the story in the trash: it is no longer listed or read, and stays stored until [emptyTrash], so
     * [restore] can bring it back exactly as it was, even after the app restarts. Writes run in the order
     * they are called, so a restore right after a trash always wins.
     */
    public suspend fun trash(id: StoryId): Outcome<Unit, StorageError>

    /** Takes the story out of the trash. A story that is not in it is left as it is. */
    public suspend fun restore(id: StoryId): Outcome<Unit, StorageError>

    /** Removes every story in the trash for good, with everything in them. */
    public suspend fun emptyTrash(): Outcome<Unit, StorageError>
}
