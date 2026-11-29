package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.assistant.EditResult
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Story

// What the assistant's changes to the setup and beats come to, apart from the session that makes them.

/** What a change the assistant asks play for comes to: the story [from] becoming [to], or an answer at once. */
internal sealed interface Assisted {
    data class Change(val from: Story, val to: Story) : Assisted

    data class Answer(val result: EditResult) : Assisted
}

/** [story] revised from [before] to [after], while nothing writes it and its setup still reads as [before]. */
internal fun revisionFor(story: Story?, writing: Boolean, before: SetupRevision, after: SetupRevision): Assisted =
    when {
        story == null || SetupRevision.of(story.setup) != before -> Assisted.Answer(EditResult.Outdated)
        writing -> Assisted.Answer(EditResult.Busy)
        else -> story.revised(after).let {
            if (it ==
                story
            ) {
                Assisted.Answer(EditResult.Made)
            } else {
                Assisted.Change(story, it)
            }
        }
    }

/** [story] with [beat] reading [after], while nothing writes or edits a beat and it still reads [before]. */
internal fun rewriteFor(story: Story?, writing: Boolean, beat: BeatId, before: String, after: String): Assisted {
    val text = after.trim().take(Story.MAX_BEAT_LENGTH)
    return when {
        story == null || text.isEmpty() || story.beats.none { it.id == beat && it.text == before } ->
            Assisted.Answer(EditResult.Outdated)
        writing || story.unsent.composer is Composer.Edit -> Assisted.Answer(EditResult.Busy)
        text == before -> Assisted.Answer(EditResult.Made)
        else -> Assisted.Change(
            story,
            story.copy(
                beats = story.beats.map {
                    if (it.id ==
                        beat
                    ) {
                        it.edited(text)
                    } else {
                        it
                    }
                },
            ),
        )
    }
}
