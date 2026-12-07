package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.flatMap
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** The player adding to what a story's chronicle says has happened. */
public fun interface AddToChronicle {
    /**
     * Adds [text], a line per event, after the newest lines of [story]'s chronicle, as the player's own: never read
     * again from the beats, never folded. Blank adds nothing.
     */
    public suspend operator fun invoke(story: StoryId, text: String): Outcome<Unit, StorageError>
}

/**
 * The lines join the newest passage, which is kept as the player's from then on; a chronicle with none yet starts
 * with a passage of their own on the latest beat. A keeper that changed the newest passage meanwhile is built on: the
 * lines join it as it then stands.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultAddToChronicle(private val stories: StoryRepository, private val ids: IdGenerator) :
    AddToChronicle {

    override suspend fun invoke(story: StoryId, text: String): Outcome<Unit, StorageError> {
        val lines = Passage.linesOf(text)
        if (lines.isEmpty()) return Outcome.Success(Unit)
        return retrying(ATTEMPTS) {
            stories.story(story).flatMap { stored -> stored?.let { add(it, lines) } ?: Outcome.Success(true) }
        }
    }

    /** Adds [lines] to [story]'s chronicle as it stands: `false` when it changed meanwhile and nothing was written. */
    private suspend fun add(story: Story, lines: List<String>): Outcome<Boolean, StorageError> {
        val latest = story.beats.lastOrNull() ?: return Outcome.Success(true)
        val newest = story.chronicle.current(story.beats).lastOrNull()
        val added = newest?.rewritten(newest.lines + lines)
            ?: Passage(
                PassageId(ids.next()),
                lines,
                listOf(latest.id),
                Passage.fingerprintOf(listOf(latest)),
                kept = true,
            )
        return stories.editChronicle(story.id, put = listOf(added), expected = listOfNotNull(newest))
    }

    private companion object {
        /** How often the lines are tried again on a chronicle that changed meanwhile. */
        const val ATTEMPTS = 3
    }
}
