package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.context.Scene
import dev.opendungeon.domain.context.ScenePerson
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode

// The parts of a play state that follow from the story and its scene alone, apart from the session that holds it.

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
 * whispered to some is shown with their names, as [scene] calls them.
 */
internal fun beatsOf(shown: Story, rewriting: Boolean, scene: Scene): List<PlayBeat> {
    val open = shown.unsent.composer
    val last = shown.beats.lastIndex
    return shown.beats.mapIndexed { index, beat ->
        val look = when {
            rewriting && index == last -> PlayBeat.Look.Rewritten
            open is Composer.Edit -> if (beat.id == open.beat) PlayBeat.Look.Editing else PlayBeat.Look.Faded
            open is Composer.Reason && index != last -> PlayBeat.Look.Faded
            else -> PlayBeat.Look.Plain
        }
        PlayBeat(beat.id, beat.kind, beat.text, look, beat.mode, to = shown.whisperedTo(beat, scene))
    }
}

/**
 * Whom [beat] was whispered to, by name, when it is a turn said so before who heard a line was left to the scene: as
 * [scene] calls them, or as the setup does until the scene is first read.
 */
private fun Story.whisperedTo(beat: Beat, scene: Scene): List<String> {
    if (beat.kind != Beat.Kind.Turn || beat.mode != TurnMode.Say) return emptyList()
    val only = beat.telling?.parts?.singleOrNull()?.heardBy as? Hearers.Only ?: return emptyList()
    val setupNames = setup.cast.associate { it.id to (it.name ?: it.role) }
    return only.people.map { scene.nameOf(it) ?: setupNames[it] ?: SOMEONE }
}

/** The line that says where the next turn is played, once the story has told anything of it. */
internal fun sceneLineOf(scene: Scene): SceneLine? =
    scene.takeIf(Scene::told)?.let { SceneLine(time = it.time, with = it.present.map(ScenePerson::name)) }

private const val SOMEONE = "someone"

internal fun Story.composerOf(open: Composer): ComposerState = when (open) {
    is Composer.Guide -> ComposerState(ComposerState.Kind.Guide, open.text, Story.MAX_NOTE_LENGTH)
    is Composer.Reason -> ComposerState(ComposerState.Kind.Reason, open.text, Story.MAX_NOTE_LENGTH)
    is Composer.Edit -> ComposerState(
        ComposerState.Kind.Edit,
        open.text,
        Story.MAX_BEAT_LENGTH,
        deletable = canSave(open.copy(text = "")),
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
            enabled = open.text.isNotBlank() && endsOnNarration(),
        )
        is Composer.Edit -> Primary.Submit(
            if (open.text.isBlank()) SubmitAction.DeleteBeat else SubmitAction.Save,
            enabled = editChanges(open) && canSave(open),
        )
    }
}
