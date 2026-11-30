package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.Story

// Small changes to a story that play makes, apart from the session that decides when.

/**
 * This story with [to]'s beats in place of [from]'s. The direction and the turn go back too, unless the player
 * changed them since, so taking a beat back never loses what they are typing now.
 */
internal fun Story.returning(from: Story, to: Story): Story = copy(
    beats = to.beats,
    guide = if (guide == from.guide) to.guide else guide,
    unsent = unsent.copy(turn = if (unsent.turn == from.unsent.turn) to.unsent.turn else unsent.turn),
)

internal fun canKeepGuide(story: Story, guide: String): Boolean = guide.isNotEmpty() && guide != story.guide

internal fun Story.withComposer(composer: Composer?): Story = copy(unsent = unsent.copy(composer = composer))

/** Whether keeping [edit] would change its beat. Spaces around the text are not a change. */
internal fun Story.editChanges(edit: Composer.Edit): Boolean =
    beats.firstOrNull { it.id == edit.beat }?.let { it.text != edit.text.trim() } ?: false

/** An emptied beat is removed, except the only one: a story always has a beat. */
internal fun Story.canSave(edit: Composer.Edit): Boolean = edit.text.isNotBlank() || beats.size > 1

/** Rewinding takes the last beat back while nothing else is open, and never the only beat. */
internal fun Story.canRewind(): Boolean = unsent.composer == null && beats.size > 1
