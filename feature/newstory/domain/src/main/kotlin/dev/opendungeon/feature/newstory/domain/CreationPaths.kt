package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryDraftRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/**
 * The way into a story. A story left half set up is offered back before any new one: resuming it opens its start page
 * as it was left, and starting anew lets it go.
 */
public interface CreationPaths {
    /** The story left half made, as far as it got, or `null` when there is none or it cannot be read. */
    public suspend fun draft(): DraftSketch?

    /** Lets the story left half set up go, so the next one starts from the default presets. */
    public suspend fun discardDraft(): Outcome<Unit, StorageError>
}

/** What a draft holds so far, to recognise it by: the start of its plot essentials, and its people, by name. */
public data class DraftSketch(val essentials: String?, val people: List<String>)

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCreationPaths(private val drafts: StoryDraftRepository) : CreationPaths {
    override suspend fun draft(): DraftSketch? = open()?.let { draft ->
        DraftSketch(
            essentials = draft.essentials.lineSequence().firstOrNull(String::isNotBlank)?.take(SKETCH_LENGTH),
            people = draft.people.mapNotNull { it.name },
        )
    }

    override suspend fun discardDraft(): Outcome<Unit, StorageError> = when (val read = drafts.openDraft()) {
        is Outcome.Failure -> read
        is Outcome.Success -> read.value?.let { drafts.discard(it.id) } ?: Outcome.Success(Unit)
    }

    /** A draft that cannot be read counts as none: the start page says so itself when it opens. */
    private suspend fun open(): StoryDraft? = (drafts.openDraft() as? Outcome.Success)?.value

    private companion object {
        /** Enough of the essentials to recognise a story by, on one line. */
        const val SKETCH_LENGTH = 120
    }
}
