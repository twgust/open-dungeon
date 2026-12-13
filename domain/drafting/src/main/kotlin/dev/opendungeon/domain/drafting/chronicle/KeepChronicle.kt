package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/**
 * Keeps a story's chronicle true to its beats while the story is open. It writes no summary of its own: the player
 * asks for lines when something worth keeping happens. What it keeps is that no line outlives what it tells.
 */
public fun interface KeepChronicle {
    /** Follows the story [story] until cancelled; it never returns by itself. */
    public suspend operator fun invoke(story: StoryId)
}

/**
 * Takes out each passage that no longer tells the beats as they read: [Chronicle.outdated][dev.opendungeon.domain.story.Chronicle.outdated].
 * A rewound or rewritten beat takes the lines read from it along, while the player's own lines stay as long as their
 * beats do.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultKeepChronicle(private val stories: StoryRepository) : KeepChronicle {

    override suspend fun invoke(story: StoryId) {
        stories.observe(story)
            .filterNotNull()
            .distinctUntilChanged { old, new -> old.beats == new.beats && old.chronicle == new.chronicle }
            .conflate()
            .collect { now ->
                val outdated = now.chronicle.outdated(now.beats)
                // Storage that fails here is tried again with the next change.
                if (outdated.isNotEmpty()) {
                    stories.editChronicle(now.id, remove = outdated.map(Passage::id), expected = outdated)
                }
            }
    }
}
