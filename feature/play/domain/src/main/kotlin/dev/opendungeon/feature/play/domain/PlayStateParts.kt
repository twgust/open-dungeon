package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.generation.GenerationError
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

/** The beats as shown: the one being written again, the one being edited, and those a composer fades. */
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
        PlayBeat(beat.id, beat.kind, beat.text, look, beat.mode, to = shown.whisperedTo(beat))
    }
}

/** Whom [beat] was said to alone, by name, when it is a turn said so. */
private fun Story.whisperedTo(beat: Beat): List<String> {
    if (beat.kind != Beat.Kind.Turn || beat.mode != TurnMode.Say) return emptyList()
    val only = beat.telling?.parts?.singleOrNull()?.heardBy as? Hearers.Only ?: return emptyList()
    return setup.cast.filter { it.id in only.people }.map { it.name ?: it.role ?: SOMEONE }
}

/** Whom the next turn can be said to alone, while it is said: everyone in the cast with a name or a role. */
internal fun Story.listeners(): List<Listener> {
    if (unsent.mode != TurnMode.Say) return emptyList()
    return setup.cast.mapNotNull { person ->
        val name = person.name ?: person.role ?: return@mapNotNull null
        Listener(person.id, name, picked = person.id in unsent.to)
    }
}

private const val SOMEONE = "someone"

internal fun composerOf(open: Composer): ComposerState = when (open) {
    is Composer.Guide -> ComposerState(ComposerState.Kind.Guide, open.text, Story.MAX_NOTE_LENGTH)
    is Composer.Reason -> ComposerState(ComposerState.Kind.Reason, open.text, Story.MAX_NOTE_LENGTH)
    is Composer.Edit -> ComposerState(ComposerState.Kind.Edit, open.text, Story.MAX_BEAT_LENGTH)
}

internal fun fixFor(error: DraftingError): Status.Fix = when {
    error == DraftingError.NoModel -> Status.Fix.ChooseModel
    error is DraftingError.Generation && error.error == GenerationError.NoProvider -> Status.Fix.ChooseModel
    else -> Status.Fix.TryAgain
}

/** Whether the story's last beat is one a model wrote. */
internal fun Story.endsOnNarration(): Boolean = beats.last().kind == Beat.Kind.Narration
