package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.ensemble.EnsembleNames
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode

// The parts of a play state that follow from the story alone, apart from the session that holds it.

/** What writing cost, once anything did: the last beat's versions, when it is one a model wrote, and in all. */
internal fun costOf(story: Story): Cost? {
    if (story.spent.signum() == 0) return null
    val last = story.beats.last().takeIf { it.kind == Beat.Kind.Narration }
    return Cost(lastBeat = last?.cost, story = story.spent)
}

/** The last beat's versions, while it can be looked through: nothing writes or covers it. */
internal fun versionsOf(story: Story, idle: Boolean): Versions? {
    val last = story.beats.last()
    val open = idle && story.unsent.composer == null && story.endsOnNarration()
    return if (open && last.versions > 1) Versions(shown = last.take + 1, count = last.versions) else null
}

/**
 * The beats as shown: the one being written again, the one being edited, and those a composer fades. A line
 * said to some alone is shown with their names.
 */
internal fun beatsOf(shown: Story, rewriting: Boolean): List<PlayBeat> {
    val open = shown.unsent.composer
    val last = shown.beats.lastIndex
    return shown.beats.mapIndexed { index, beat ->
        val look = when {
            rewriting && index == last -> PlayBeat.Look.Rewritten
            open is Composer.Edit -> if (beat.id == open.beat) PlayBeat.Look.Editing else PlayBeat.Look.Faded
            open is Composer.Reason && index != last -> PlayBeat.Look.Faded
            else -> PlayBeat.Look.Plain
        }
        val mover = shown.moverOf(beat)
        val action = mover != null && beat.cue?.act == Act.Do
        PlayBeat(beat.id, beat.kind, beat.text, look, beat.mode, mover = mover, action = action)
    }
}

internal fun Story.composerOf(open: Composer): ComposerState = when (open) {
    is Composer.Guide -> ComposerState(ComposerState.Kind.Guide, open.text, Story.MAX_NOTE_LENGTH)
    is Composer.Reason -> ComposerState(ComposerState.Kind.Reason, open.text, Story.MAX_NOTE_LENGTH)
    is Composer.Edit -> ComposerState(
        ComposerState.Kind.Edit,
        open.text,
        Story.MAX_BEAT_LENGTH,
        deletable = canSave(open.copy(text = "")),
        rewindable = rewindable(open),
    )
}

internal fun fixFor(error: DraftingError): Status.Fix = when {
    error == DraftingError.NoModel -> Status.Fix.ChooseModel
    error is DraftingError.Generation && error.error == GenerationError.NoProvider -> Status.Fix.ChooseModel
    else -> Status.Fix.TryAgain
}

/** Whether the story's last beat is one a model wrote. */
internal fun Story.endsOnNarration(): Boolean = beats.last().kind == Beat.Kind.Narration

/** The bar's main act: Stop while a model [writing], else what the open composer does, else Continue or Send. */
internal fun Story.primaryOf(writing: Boolean): Primary {
    if (writing) return Primary.Stop
    return when (val open = unsent.composer) {
        null -> Primary.Advance(sends = unsent.turn.isNotBlank())
        is Composer.Guide -> Primary.Submit(
            if (guide == null) SubmitAction.AddGuide else SubmitAction.UpdateGuide,
            enabled = canKeepGuide(this, open.text.trim()),
        )
        is Composer.Reason -> Primary.Submit(
            SubmitAction.Retry,
            enabled = endsOnNarration(),
        )
        is Composer.Edit -> Primary.Submit(
            if (open.text.isBlank()) SubmitAction.DeleteBeat else SubmitAction.Save,
            enabled = editChanges(open) && canSave(open),
        )
    }
}

/** Who of the cast says or does [beat], in a story the cast tells. */
private fun Story.moverOf(beat: Beat): String? {
    val by = beat.cue?.by as? Actor.Person ?: return null
    return setup.cast.firstOrNull { it.id == by.id }?.let(EnsembleNames::of)
}
