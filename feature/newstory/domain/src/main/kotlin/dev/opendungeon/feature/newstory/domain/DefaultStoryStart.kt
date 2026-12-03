package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveDraftingModel
import dev.opendungeon.domain.drafting.WriteOpening
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.story.BeginStory
import dev.opendungeon.domain.story.BuiltInPresets
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.PresetPart
import dev.opendungeon.domain.story.PresetRepository
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryDraftRepository
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * [StoryStart] as one queue of verbs, each run to its end before the next, so two taps never race over the draft.
 * Writing the opening runs apart, and reports back through the queue.
 */
@Suppress("TooManyFunctions") // The verbs of StoryStart; everything else here is private.
internal class DefaultStoryStart(
    private val scope: CoroutineScope,
    private val drafts: StoryDraftRepository,
    private val presets: PresetRepository,
    private val ids: IdGenerator,
    private val writeOpening: WriteOpening,
    private val beginStory: BeginStory,
    drafter: ResolveDraftingModel,
) : StoryStart {

    private val mutableState = MutableStateFlow<StartState?>(null)
    override val state: StateFlow<StartState?> = mutableState.asStateFlow()

    private val outcomeChannel = Channel<StartOutcome>(Channel.BUFFERED)
    override val outcomes: Flow<StartOutcome> = outcomeChannel.receiveAsFlow()

    private val actions = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    private var draft: StoryDraft? = null
    private var own: Map<PresetPart, List<Preset>> = PresetPart.entries.associateWith { emptyList() }
    private var where: Where = Where.Overview
    private var notice: Pending? = null
    private var model: DraftingModel? = null
    private var beginning: Beginning? = null
    private var writing: Job? = null

    init {
        scope.launch { for (action in actions) action() }
        PresetPart.entries.forEach { part ->
            scope.launch { presets.own(part).collect { list -> enqueue { own = own + (part to list) } } }
        }
        scope.launch { drafter().collect { found -> enqueue { model = found } } }
    }

    override fun open() = enqueue {
        if (draft != null) return@enqueue
        val read = when (val opened = drafts.openDraft()) {
            is Outcome.Failure -> return@enqueue outcomeChannel.send(StartOutcome.Failed(opened.error))
            is Outcome.Success -> opened.value
        }
        // A fresh draft that cannot be stored still works: the next change that stores tries again.
        draft = read ?: fresh().also { made -> (drafts.save(made) as? Outcome.Failure)?.let { notSaved(it.error) } }
    }

    override fun openPart(part: TextPart) = onOverview { where = Where.Part(part) }

    override fun openCards() = onOverview { where = Where.Cards }

    override fun openLimits() = onOverview { where = Where.Limits }

    override fun back() = enqueue {
        when (val at = where) {
            Where.Overview -> if (beginning is Beginning.Writing) stopWriting() else leave()
            is Where.Part -> where = if (at.renaming != null) at.copy(renaming = null) else Where.Overview
            Where.Cards, Where.Limits -> where = Where.Overview
            is Where.Editing -> cancelEditing(at)
        }
    }

    override fun pick(preset: PresetId) = onPart { at ->
        val part = at.part.presets ?: return@onPart
        val picked = all(part).firstOrNull { it.id == preset } ?: return@onPart
        val before = draft ?: return@onPart
        if (before.presetOf(part) == picked.id && before.textOf(part) == picked.text) return@onPart
        if (commit(before.with(part, picked.text, picked.id))) {
            notice = Pending(Notice.Picked(picked.name)) { commit(before) }
        }
    }

    override fun edit() = onPart { at ->
        val words = draft?.textOf(at.part) ?: return@onPart
        val basedOn = at.part.presets?.let { selected(it)?.name }
        where = Where.Editing(EditTarget.Part(at.part, basedOn), original = words, text = words, from = at)
    }

    override fun editCard(card: CardRef) = enqueue {
        if (where != Where.Cards) return@enqueue
        val current = draft ?: return@enqueue
        val text = when (card) {
            is CardRef.Person -> current.people.firstOrNull { it.id == card.id }?.let(CardText::of)
            is CardRef.Lore -> current.lore.firstOrNull { it.id == card.id }?.let(CardText::of)
        } ?: return@enqueue
        val kind = cardsOf(current).first { it.ref == card }.kind
        where = Where.Editing(EditTarget.Card(card, kind), original = text, text = text, from = Where.Cards)
    }

    override fun newCard(kind: CardTemplate.Kind) = enqueue {
        if (where != Where.Cards) return@enqueue
        val current = draft ?: return@enqueue
        if (kind !in templatesFor(current)) return@enqueue
        val template = CardTemplate.of(kind).text
        val target = EditTarget.Card(ref = null, kind = cardKindOf(kind))
        where = Where.Editing(target, original = template, text = template, from = Where.Cards, lore = kind.lore)
    }

    override fun type(text: String) = onEditing { at -> where = at.copy(text = text, confirming = false) }

    override fun save() = onEditing { at ->
        if (!canSave(at)) return@onEditing
        val before = draft ?: return@onEditing
        val saved = when (val target = at.target) {
            is EditTarget.Part -> savePart(before, target.part, at.text)
            is EditTarget.Card -> saveCard(before, target, at)
        }
        if (saved) where = at.from
    }

    override fun cancel() = onEditing { at -> cancelEditing(at) }

    override fun discard(confirmed: Boolean) = onEditing { at ->
        if (!at.confirming) return@onEditing
        where = if (confirmed) at.from else at.copy(confirming = false)
    }

    override fun deleteCard() = onEditing { at ->
        val ref = (at.target as? EditTarget.Card)?.ref ?: return@onEditing
        val before = draft ?: return@onEditing
        val name = cardsOf(before).firstOrNull { it.ref == ref }?.name ?: return@onEditing
        val after = when (ref) {
            is CardRef.Person -> before.withoutPerson(ref.id)
            is CardRef.Lore -> before.withoutLore(ref.id)
        }
        if (commit(after)) {
            where = Where.Cards
            notice = Pending(Notice.DeletedCard(name)) { commit(before) }
        }
    }

    override fun rename(preset: PresetId) = onPart { at ->
        val part = at.part.presets ?: return@onPart
        val mine = own.getValue(part).firstOrNull { it.id == preset } ?: return@onPart
        where = at.copy(renaming = Renaming(mine, mine.name, canSave = false))
    }

    override fun typeName(name: String) = onPart { at ->
        val renaming = at.renaming ?: return@onPart
        where = at.copy(renaming = renaming.copy(name = name, canSave = canRename(renaming.preset, name)))
    }

    override fun finishRename(confirmed: Boolean) = onPart { at ->
        val renaming = at.renaming ?: return@onPart
        if (confirmed) {
            if (!canRename(renaming.preset, renaming.name)) return@onPart
            when (val stored = presets.save(renaming.preset.copy(name = Preset.name(renaming.name)))) {
                is Outcome.Failure -> return@onPart notSaved(stored.error)
                is Outcome.Success -> Unit
            }
        }
        where = at.copy(renaming = null)
    }

    override fun deletePreset(preset: PresetId) = onPart { at ->
        val part = at.part.presets ?: return@onPart
        val mine = own.getValue(part).firstOrNull { it.id == preset } ?: return@onPart
        val before = draft ?: return@onPart
        when (val deleted = presets.delete(mine.id)) {
            is Outcome.Failure -> return@onPart notSaved(deleted.error)
            is Outcome.Success -> Unit
        }
        // The part keeps its words: they were the player's before they were a preset.
        if (before.presetOf(part) == mine.id) commit(before.with(part, before.textOf(part), preset = null))
        notice = Pending(Notice.DeletedPreset(mine.name)) {
            if (presets.save(mine) is Outcome.Success) commit(before) else false
        }
    }

    override fun undo() = enqueue {
        val pending = notice ?: return@enqueue
        notice = null
        pending.undo()
    }

    override fun dismissNotice() = enqueue { notice = null }

    override fun setLimits(limits: ContentLimits) = enqueue {
        if (where != Where.Limits) return@enqueue
        val before = draft ?: return@enqueue
        commit(before.copy(limits = limits.copy(note = limits.note?.trim()?.takeIf(String::isNotEmpty))))
    }

    override fun begin() = onOverview {
        val current = draft ?: return@onOverview
        if (beginning is Beginning.Writing) return@onOverview
        val writer = model ?: return@onOverview run {
            beginning = Beginning.Failed(StartFailure.Drafting(DraftingError.NoModel))
        }
        beginning = Beginning.Writing("")
        writing = scope.launch {
            writeOpening(current, writer).collect { progress -> enqueue { onOpening(current, progress) } }
        }
    }

    private suspend fun onOpening(from: StoryDraft, progress: WritingProgress) {
        if (beginning !is Beginning.Writing) return
        when (progress) {
            is WritingProgress.Writing -> beginning = Beginning.Writing(progress.text)
            is WritingProgress.Failed -> beginning = Beginning.Failed(StartFailure.Drafting(progress.error))
            is WritingProgress.Written -> when (val begun = beginStory(from, progress.text)) {
                is Outcome.Failure -> beginning = Beginning.Failed(StartFailure.Storage(begun.error))
                is Outcome.Success -> {
                    beginning = null
                    outcomeChannel.send(StartOutcome.Begun(begun.value))
                }
            }
        }
    }

    private fun stopWriting() {
        writing?.cancel()
        writing = null
        beginning = null
    }

    private suspend fun leave() {
        stopWriting()
        outcomeChannel.send(StartOutcome.Left)
    }

    private fun cancelEditing(at: Where.Editing) {
        where = if (changed(at)) at.copy(confirming = true) else at.from
    }

    /**
     * Saves a part's words. Essentials are the draft's alone. Words from one of the player's own presets change it with
     * them; words from one of the app's, or from none, become the player's own copy, numbered after what they were.
     */
    private suspend fun savePart(before: StoryDraft, part: TextPart, text: String): Boolean {
        val words = part.kept(text)
        val presetPart = part.presets ?: return saveEssentials(before, words)
        val current = selected(presetPart)
        return if (current != null && current.own) {
            saveToOwn(before, current, words)
        } else {
            saveAsCopy(before, presetPart, base = current?.name ?: BuiltInPresets.default(presetPart).name, words)
        }
    }

    private suspend fun saveEssentials(before: StoryDraft, words: String): Boolean {
        if (!commit(before.copy(essentials = words))) return false
        notice = Pending(Notice.Saved) { commit(before) }
        return true
    }

    /** The words in the part and in the player's own preset [current], which the part stays. */
    private suspend fun saveToOwn(before: StoryDraft, current: Preset, words: String): Boolean {
        when (val stored = presets.save(current.copy(text = words))) {
            is Outcome.Failure -> return false.also { notSaved(stored.error) }
            is Outcome.Success -> Unit
        }
        if (!commit(before.with(current.part, words, current.id))) return false
        notice = Pending(Notice.Saved) { presets.save(current) is Outcome.Success && commit(before) }
        return true
    }

    /** The words as the player's own new preset, named after the one they were, which the part then is. */
    private suspend fun saveAsCopy(before: StoryDraft, part: PresetPart, base: String, words: String): Boolean {
        val copy = Preset(
            id = PresetId(ids.next()),
            part = part,
            name = Preset.copyName(base, all(part).map(Preset::name)),
            text = words,
            own = true,
        )
        when (val stored = presets.save(copy)) {
            is Outcome.Failure -> return false.also { notSaved(stored.error) }
            is Outcome.Success -> Unit
        }
        if (!commit(before.with(part, words, copy.id))) return false
        notice =
            Pending(Notice.SavedAsPreset(copy.name)) { presets.delete(copy.id) is Outcome.Success && commit(before) }
        return true
    }

    private suspend fun saveCard(before: StoryDraft, target: EditTarget.Card, at: Where.Editing): Boolean {
        val after = when (val ref = target.ref) {
            null -> when (val kind = at.lore) {
                null -> CardText.person(CharacterId(ids.next()), at.text)
                    ?.let { before.withPerson(it, asYou = target.kind == CardKind.You) }
                else -> CardText.lore(LoreId(ids.next()), kind, at.text)?.let(before::withLore)
            }
            is CardRef.Person -> CardText.person(ref.id, at.text)
                ?.let { before.withPerson(it, asYou = target.kind == CardKind.You) }
            is CardRef.Lore -> {
                val kind = before.lore.firstOrNull { it.id == ref.id }?.kind ?: return false
                CardText.lore(ref.id, kind, at.text)?.let(before::withLore)
            }
        } ?: return false
        if (!commit(after)) return false
        notice = Pending(Notice.Saved) { commit(before) }
        return true
    }

    /** A new card can be saved once it reads as one; a part or a card that exists, once it also changed. */
    private fun canSave(at: Where.Editing): Boolean = when (val target = at.target) {
        is EditTarget.Part -> changed(at)
        is EditTarget.Card -> (target.ref == null || changed(at)) && readsAsCard(at, target)
    }

    /** Whether the text typed makes a card: a lore card needs a name, a person anything at all. */
    private fun readsAsCard(at: Where.Editing, target: EditTarget.Card): Boolean {
        val lore =
            at.lore ?: (target.ref as? CardRef.Lore)?.let { ref -> draft?.lore?.firstOrNull { it.id == ref.id }?.kind }
        return when {
            lore != null -> CardText.lore(LoreId(PREVIEW), lore, at.text) != null
            target.ref is CardRef.Lore -> false
            else -> CardText.person(CharacterId(PREVIEW), at.text) != null
        }
    }

    /** Whether [at] holds a change worth keeping: what is typed differs from what it was, once kept as it is kept. */
    private fun changed(at: Where.Editing): Boolean = when (val target = at.target) {
        is EditTarget.Part -> target.part.kept(at.text) != target.part.kept(at.original)
        is EditTarget.Card -> at.text.trim() != at.original.trim()
    }

    private fun canRename(preset: Preset, name: String): Boolean {
        val kept = Preset.name(name)
        if (kept.isEmpty() || kept == preset.name) return false
        return all(preset.part).none { it.id != preset.id && it.name.equals(kept, ignoreCase = true) }
    }

    /** Stores [after] as the draft; when it cannot be stored, says so and keeps the draft as it was. */
    private suspend fun commit(after: StoryDraft): Boolean = when (val stored = drafts.save(after)) {
        is Outcome.Failure -> false.also { notSaved(stored.error) }
        is Outcome.Success -> true.also { draft = after }
    }

    private fun notSaved(error: StorageError) {
        notice = Pending(Notice.NotSaved(error)) { false }
    }

    private fun fresh(): StoryDraft {
        val instructions = BuiltInPresets.default(PresetPart.Instructions)
        val note = BuiltInPresets.default(PresetPart.AuthorsNote)
        return StoryDraft(
            id = DraftId(ids.next()),
            instructions = StorySetup.instructions(instructions.text),
            instructionsPreset = instructions.id,
            authorsNote = StoryStyle.note(note.text),
            authorsNotePreset = note.id,
        )
    }

    private fun all(part: PresetPart): List<Preset> = BuiltInPresets.of(part) + own.getValue(part)

    /** The preset the part's words are, when its draft names one that still exists. */
    private fun selected(part: PresetPart): Preset? = draft?.presetOf(part)?.let { id ->
        all(part).firstOrNull {
            it.id ==
                id
        }
    }

    private fun render() {
        val current = draft ?: return
        mutableState.value = StartState(
            parts = Parts(
                instructions = PresetPartText(current.instructions, selected(PresetPart.Instructions)?.name),
                authorsNote = PresetPartText(current.authorsNote, selected(PresetPart.AuthorsNote)?.name),
                essentials = current.essentials,
                cards = cardsOf(current),
                limits = current.limits,
            ),
            screen = screenOf(current),
            notice = notice?.notice,
            writer = model?.model?.name,
            beginning = beginning,
        )
    }

    private fun screenOf(current: StoryDraft): StartScreen = when (val at = where) {
        Where.Overview -> StartScreen.Overview
        is Where.Part -> StartScreen.PartOpen(
            part = at.part,
            text = current.textOf(at.part),
            presets = at.part.presets?.let { part ->
                PresetChoice(selected(part), BuiltInPresets.of(part), own.getValue(part), at.renaming)
            },
        )
        Where.Cards -> StartScreen.Cards(cardsOf(current), templatesFor(current))
        Where.Limits -> StartScreen.Limits(current.limits)
        is Where.Editing -> StartScreen.Editing(
            target = at.target,
            text = at.text,
            canSave = canSave(at),
            canDelete = (at.target as? EditTarget.Card)?.ref != null,
            confirmingDiscard = at.confirming,
        )
    }

    private fun cardsOf(current: StoryDraft): List<CardSummary> =
        listOfNotNull(current.protagonist?.let { summary(CardRef.Person(it.id), CardKind.You, it.name, it.role) }) +
            current.cast.map { summary(CardRef.Person(it.id), CardKind.Person, it.name, it.role ?: it.wants) } +
            current.lore.map { card ->
                summary(
                    CardRef.Lore(card.id),
                    CardKind.of(card.kind),
                    card.name,
                    card.description?.lineSequence()?.first(),
                )
            }

    private fun summary(ref: CardRef, kind: CardKind, name: String?, line: String?) =
        CardSummary(ref, kind, name ?: line ?: "", line?.takeIf { name != null })

    /** The templates a new card can start from: the player's character only while there is none. */
    private fun templatesFor(current: StoryDraft): List<CardTemplate.Kind> =
        CardTemplate.Kind.entries.filter { it != CardTemplate.Kind.You || current.protagonist == null }

    private fun cardKindOf(kind: CardTemplate.Kind): CardKind = when (kind) {
        CardTemplate.Kind.You -> CardKind.You
        CardTemplate.Kind.Person -> CardKind.Person
        else -> CardKind.of(requireNotNull(kind.lore) { "Every other template makes a lore card" })
    }

    private fun enqueue(action: suspend () -> Unit) {
        actions.trySend {
            action()
            render()
        }
    }

    private fun onOverview(action: suspend () -> Unit) = enqueue { if (where == Where.Overview) action() }

    private fun onPart(action: suspend (Where.Part) -> Unit) = enqueue { (where as? Where.Part)?.let { action(it) } }

    private fun onEditing(action: suspend (Where.Editing) -> Unit) =
        enqueue { (where as? Where.Editing)?.let { action(it) } }

    /** Where the player is, with what that screen keeps that the draft does not. */
    private sealed interface Where {
        data object Overview : Where

        data class Part(val part: TextPart, val renaming: Renaming? = null) : Where

        data object Cards : Where

        data object Limits : Where

        data class Editing(
            val target: EditTarget,
            val original: String,
            val text: String,
            val from: Where,
            /** What a new lore card is of; `null` for a person, or a card that exists. */
            val lore: LoreKind? = null,
            val confirming: Boolean = false,
        ) : Where
    }

    /** A notice, and how to take back what it is about; the undo says whether it could. */
    private class Pending(val notice: Notice, val undo: suspend () -> Boolean)

    private companion object {
        /** The id a card is read under only to see whether it reads as one. */
        const val PREVIEW = "preview"
    }
}

/** The words of [part] as the draft has them. */
internal fun StoryDraft.textOf(part: TextPart): String = when (part) {
    TextPart.Instructions -> instructions
    TextPart.AuthorsNote -> authorsNote
    TextPart.Essentials -> essentials
}

internal fun StoryDraft.textOf(part: PresetPart): String = when (part) {
    PresetPart.Instructions -> instructions
    PresetPart.AuthorsNote -> authorsNote
}

internal fun StoryDraft.presetOf(part: PresetPart): PresetId? = when (part) {
    PresetPart.Instructions -> instructionsPreset
    PresetPart.AuthorsNote -> authorsNotePreset
}

/** This draft with [part]'s words [text], as the part keeps them, from [preset]. */
internal fun StoryDraft.with(part: PresetPart, text: String, preset: PresetId?): StoryDraft = when (part) {
    PresetPart.Instructions -> copy(instructions = StorySetup.instructions(text), instructionsPreset = preset)
    PresetPart.AuthorsNote -> copy(authorsNote = StoryStyle.note(text), authorsNotePreset = preset)
}

/** [text] as [this] part keeps it: trimmed and cut to its length. */
internal fun TextPart.kept(text: String): String = when (this) {
    TextPart.Instructions -> StorySetup.instructions(text)
    TextPart.AuthorsNote -> StoryStyle.note(text)
    TextPart.Essentials -> StorySetup.essentials(text)
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultStoryStartFactory(
    private val drafts: StoryDraftRepository,
    private val presets: PresetRepository,
    private val ids: IdGenerator,
    private val writeOpening: WriteOpening,
    private val beginStory: BeginStory,
    private val drafter: ResolveDraftingModel,
) : StoryStart.Factory {
    override fun create(scope: CoroutineScope): StoryStart =
        DefaultStoryStart(scope, drafts, presets, ids, writeOpening, beginStory, drafter)
}
