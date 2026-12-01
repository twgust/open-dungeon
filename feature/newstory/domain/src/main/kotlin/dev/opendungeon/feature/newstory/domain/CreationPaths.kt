package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryDraftRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/**
 * The ways to start a story. A story left half made is offered back before any new one: resuming it opens the custom
 * wizard where it was left, and starting anew lets it go.
 */
public interface CreationPaths {
    /** The story left half made, as far as it got, or `null` when there is none or it cannot be read. */
    public suspend fun draft(): DraftSketch?

    /** Lets the story left half made go, so the next custom story starts from nothing. */
    public suspend fun discardDraft(): Outcome<Unit, StorageError>
}

/** What a draft holds so far, to recognise it by: its [genres] and its [premise], once chosen. */
public data class DraftSketch(val genres: List<String>, val premise: String?)

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCreationPaths(private val drafts: StoryDraftRepository) : CreationPaths {
    override suspend fun draft(): DraftSketch? = open()?.let { draft ->
        DraftSketch(genres = draft.genres.map { it.text }, premise = draft.premise?.text)
    }

    override suspend fun discardDraft(): Outcome<Unit, StorageError> = when (val read = drafts.openDraft()) {
        is Outcome.Failure -> read
        is Outcome.Success -> read.value?.let { drafts.discard(it.id) } ?: Outcome.Success(Unit)
    }

    /** A draft that cannot be read counts as none: the custom wizard says so itself when it opens. */
    private suspend fun open(): StoryDraft? = (drafts.openDraft() as? Outcome.Success)?.value
}
