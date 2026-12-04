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

/**
 * The caret positions in [edit] the story can be rewound to, taking out the beat's words after the caret and every
 * beat after it: those where that takes something out and leaves the story a beat. `null` when there are none.
 */
internal fun Story.rewindable(edit: Composer.Edit): IntRange? {
    val index = beats.indexOfFirst { it.id == edit.beat }
    if (index < 0 || (index == 0 && edit.text.isBlank())) return null
    // The first beat keeps at least a word; any later one may go whole.
    val from = if (index == 0) edit.text.indexOfFirst { !it.isWhitespace() } + 1 else 0
    // Words after the caret are taken out up to the last one; past it, only beats after can be.
    val until = if (index < beats.lastIndex) edit.text.length else edit.text.indexOfLast { !it.isWhitespace() }
    return (from..until).takeUnless(IntRange::isEmpty)
}

/**
 * This story rewound to [caret] in [edit]: the beat's words before the caret, as edited, and none of the beats
 * after. A beat left without words goes too. `null` where [rewindable] offers no rewinding.
 */
internal fun Story.rewoundTo(edit: Composer.Edit, caret: Int): Story? {
    if (caret !in (rewindable(edit) ?: return null)) return null
    val index = beats.indexOfFirst { it.id == edit.beat }
    val beat = beats[index]
    val kept = edit.text.take(caret).trim()
    val cut = when (kept) {
        "" -> emptyList()
        beat.text -> listOf(beat)
        else -> listOf(beat.edited(kept))
    }
    return copy(beats = beats.take(index) + cut).withComposer(null)
}
