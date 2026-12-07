package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.flatMap
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** The player asking for a story's chronicle to be summarized again from the start. */
public fun interface ResummarizeChronicle {
    /**
     * Takes every line a model wrote out of [story]'s chronicle, so its beats are read again as they now stand. Lines
     * the player wrote or rewrote stay.
     */
    public suspend operator fun invoke(story: StoryId): Outcome<Unit, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultResummarizeChronicle(private val stories: StoryRepository) : ResummarizeChronicle {

    override suspend fun invoke(story: StoryId): Outcome<Unit, StorageError> = retrying(ATTEMPTS) {
        stories.story(story).flatMap { stored ->
            val written = stored?.chronicle?.passages.orEmpty().filterNot(Passage::kept)
            if (written.isEmpty()) {
                Outcome.Success(true)
            } else {
                stories.editChronicle(story, remove = written.map(Passage::id), expected = written)
            }
        }
    }

    private companion object {
        /** How often it is tried again on a chronicle that changed meanwhile. */
        const val ATTEMPTS = 3
    }
}
