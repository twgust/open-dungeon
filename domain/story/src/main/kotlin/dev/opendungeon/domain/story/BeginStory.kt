package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** Turns a finished draft into a story that play starts from, and closes the draft. */
public interface BeginStory {
    /**
     * Makes a story of [draft]'s parts with [opening] as its first beat, and stores it in place of the draft. The
     * opening must say something: a story begins from it.
     */
    public suspend operator fun invoke(draft: StoryDraft, opening: String): Outcome<StoryId, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultBeginStory(private val repository: StoryRepository, private val ids: IdGenerator) : BeginStory {

    override suspend fun invoke(draft: StoryDraft, opening: String): Outcome<StoryId, StorageError> {
        val first = opening.trim().take(Story.MAX_BEAT_LENGTH).trimEnd()
        require(first.isNotEmpty()) { "A story begins from its opening, and this one is blank" }
        val story = Story(
            id = StoryId(ids.next()),
            setup = StorySetup(
                instructions = draft.instructions,
                essentials = draft.essentials,
                protagonist = draft.protagonist,
                limits = draft.limits,
                cast = draft.cast,
                lore = draft.lore,
            ),
            beats = listOf(Beat(BeatId(ids.next()), Beat.Kind.Opening, first)),
            style = StoryStyle(note = draft.authorsNote.ifEmpty { null }),
        )
        return when (val begun = repository.begin(story, from = draft.id)) {
            is Outcome.Failure -> begun
            is Outcome.Success -> Outcome.Success(story.id)
        }
    }
}
