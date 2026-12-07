package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** The player correcting what a story's chronicle says has happened. */
public fun interface RewritePassage {
    /**
     * Rewrites the passage [passage] of [story]'s chronicle as [text], a line per event, as the player's own from now
     * on: never read again from its beats, never folded. Blank leaves it with no lines. Nothing changes when the text
     * says what the passage already does, or the passage no longer tells the story's beats as they stand.
     */
    public suspend operator fun invoke(story: StoryId, passage: PassageId, text: String): Outcome<Unit, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultRewritePassage(private val stories: StoryRepository) : RewritePassage {

    override suspend fun invoke(story: StoryId, passage: PassageId, text: String): Outcome<Unit, StorageError> {
        val stored = when (val read = stories.story(story)) {
            is Outcome.Failure -> return read
            is Outcome.Success -> read.value ?: return Outcome.Success(Unit)
        }
        val before = stored.chronicle.current(stored.beats).firstOrNull { it.id == passage }
            ?: return Outcome.Success(Unit)
        val lines = Passage.linesOf(text)
        if (lines == before.lines) return Outcome.Success(Unit)
        // Rewritten meanwhile, by a keeper that got there first, it is left as it now stands: nothing is lost unseen.
        val rewritten = before.rewritten(lines)
        return when (val edited = stories.editChronicle(story, put = listOf(rewritten), expected = listOf(before))) {
            is Outcome.Failure -> edited
            is Outcome.Success -> Outcome.Success(Unit)
        }
    }
}
