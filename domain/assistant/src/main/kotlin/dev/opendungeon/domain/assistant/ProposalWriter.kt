package dev.opendungeon.domain.assistant

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import kotlinx.coroutines.flow.first

/**
 * Writes an approved change, unless what it would change has changed since it was proposed. Cards are written to the
 * story's storage, which play follows; the setup and beats are play's own to change, and check, through [StoryEdits].
 */
internal class ProposalWriter(private val stories: StoryRepository) {

    suspend fun write(story: StoryId, change: Change, edits: StoryEdits): Outcome<EditResult, StorageError> =
        when (change) {
            is Change.AddPerson -> stories.addPerson(story, change.card).made()
            is Change.EditPerson -> editPerson(story, change)
            is Change.AddLore -> stories.putLore(story, change.card).made()
            is Change.EditLore -> if (loreOf(story, change.before.id) == change.before) {
                stories.putLore(story, change.after).made()
            } else {
                OUTDATED
            }
            is Change.RemoveLore -> if (loreOf(story, change.card.id) == change.card) {
                stories.removeLore(story, change.card.id).made()
            } else {
                OUTDATED
            }
            is Change.ReviseSetup -> Outcome.Success(edits.reviseSetup(change.before, change.after))
            is Change.RewriteBeat -> Outcome.Success(edits.rewriteBeat(change.beat, change.before, change.after))
        }

    /** The assistant writes the lines of a card it sees; the person's properties and secret stay as they are. */
    private suspend fun editPerson(story: StoryId, change: Change.EditPerson): Outcome<EditResult, StorageError> {
        val held = stories.observe(story).first()?.setup?.people?.firstOrNull { it.id == change.before.id }
        if (held?.card() != change.before) return OUTDATED
        return stories.updateCard(story, change.after.copy(properties = held.properties, secret = held.secret)).made()
    }

    private suspend fun loreOf(story: StoryId, id: LoreId) =
        stories.observe(story).first()?.setup?.lore?.firstOrNull { it.id == id }

    private fun Outcome<Unit, StorageError>.made(): Outcome<EditResult, StorageError> = map { EditResult.Made }

    private companion object {
        val OUTDATED: Outcome<EditResult, StorageError> = Outcome.Success(EditResult.Outdated)
    }
}
