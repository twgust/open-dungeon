package dev.opendungeon.data.story

import dev.opendungeon.core.database.story.DraftCharacterEntity
import dev.opendungeon.core.database.story.DraftLoreEntity
import dev.opendungeon.core.database.story.StoredDraft
import dev.opendungeon.core.database.story.StoryDraftEntity
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Voice

/*
 * Enum values are written as fixed storage names (see StorageNames.kt), and an unknown name falls back
 * to the safest reading instead of failing the whole draft.
 */

internal fun StoryDraft.toStored(): StoredDraft = StoredDraft(
    draft = StoryDraftEntity(
        id = id.value,
        limitDesire = limits.desire.storageName,
        limitViolence = limits.violence.storageName,
        limitNote = limits.note,
        instructions = instructions,
        instructionsPreset = instructionsPreset?.value,
        authorNote = authorsNote,
        authorNotePreset = authorsNotePreset?.value,
        essentials = essentials,
    ),
    characters = listOfNotNull(protagonist?.toEntity(id, Slot.PROTAGONIST, position = 0)) +
        cast.mapIndexed { index, person -> person.toEntity(id, Slot.CAST, position = index) },
    lore = lore.mapIndexed { index, card -> card.toEntity(id, position = index) },
)

internal fun StoredDraft.toDomain(): StoryDraft {
    val bySlot = characters.sortedBy(DraftCharacterEntity::position).groupBy(DraftCharacterEntity::slot)
    return StoryDraft(
        id = DraftId(draft.id),
        instructions = StorySetup.instructions(draft.instructions),
        instructionsPreset = draft.instructionsPreset?.let(::PresetId),
        authorsNote = StoryStyle.note(draft.authorNote),
        authorsNotePreset = draft.authorNotePreset?.let(::PresetId),
        essentials = StorySetup.essentials(draft.essentials),
        protagonist = bySlot[Slot.PROTAGONIST]?.firstOrNull()?.toCharacter(),
        cast = bySlot[Slot.CAST].orEmpty().map { it.toCharacter() },
        lore = lore.sortedBy(DraftLoreEntity::position).mapNotNull { it.toCard() },
        limits = ContentLimits(
            desire = desireOf(draft.limitDesire),
            violence = violenceOf(draft.limitViolence),
            note = draft.limitNote,
        ),
    )
}

private object Slot {
    const val PROTAGONIST = "protagonist"
    const val CAST = "cast"
}

private fun Character.toEntity(draftId: DraftId, slot: String, position: Int) = DraftCharacterEntity(
    id = id.value,
    draftId = draftId.value,
    slot = slot,
    position = position,
    role = role,
    name = name,
    // The old single-line columns are left empty: the card column holds what they held.
    age = null,
    gender = null,
    appearance = null,
    personality = personality,
    speech = voice.style,
    voiceLine = null,
    wants = wants,
    flaw = flaw,
    habit = null,
    goodAt = goodAt,
    secretKind = secret.storageName,
    secretText = secret.storedText,
    card = toCardColumns(),
)

private fun DraftCharacterEntity.toCharacter() = Character(
    id = CharacterId(id),
    role = role,
    name = name,
    personality = personality,
    voice = Voice(style = speech),
    wants = wants,
    flaw = flaw,
    goodAt = goodAt,
    secret = secretOf(secretKind, secretText),
).withStoredLists(card, LegacyCardLines(age, gender, appearance, voiceLine, habit))

private fun LoreCard.toEntity(draft: DraftId, position: Int) = DraftLoreEntity(
    id = id.value,
    draftId = draft.value,
    position = position,
    kind = kind.storageName,
    name = name,
    description = description,
    triggers = triggers,
)

private fun DraftLoreEntity.toCard(): LoreCard? =
    LoreCard.of(LoreId(id), loreKindOf(kind), name, description.orEmpty(), triggers.orEmpty())
