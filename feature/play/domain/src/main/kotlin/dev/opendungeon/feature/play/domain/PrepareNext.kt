package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.WriteBeat
import dev.opendungeon.domain.story.Story
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Lets [writer] do ahead, in this scope, what the beat after [story] can start before the player's turn, with [model];
 * nothing without one. It only saves time: whatever it does not finish, or fails at, the next beat does for itself, so
 * nothing of it is reported.
 */
@Suppress("TooGenericExceptionCaught")
internal fun CoroutineScope.prepareNext(writer: WriteBeat, story: Story, model: DraftingModel?) {
    if (model == null) return
    launch {
        try {
            writer.prepare(story, model)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A writer that throws has a bug, and play outlives it: the next beat does its own work.
        }
    }
}
