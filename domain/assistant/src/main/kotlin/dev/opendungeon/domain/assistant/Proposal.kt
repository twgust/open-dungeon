package dev.opendungeon.domain.assistant

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterLine
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.SetupRevision

@JvmInline
public value class ProposalId(public val value: Int)

/** A change the assistant proposed, and what became of it. Nothing is written until the player approves it. */
public data class Proposal(val id: ProposalId, val change: Change, val state: ProposalState = ProposalState.Pending) {
    /** What the change does, field by field, as the player reviews it. */
    val diff: List<DiffLine> get() = change.diff()
}

public enum class ProposalState {
    /** Waiting for the player. */
    Pending,

    Applied,

    Rejected,

    /** What it would change has changed or gone since it was proposed, so it was not applied. */
    Outdated,
}

/** One field of a change: what it held, and what it would hold; `null` for none. */
public data class DiffLine(val field: DiffField, val before: String?, val after: String?)

/** The fields a change can touch, each shown under its own label. */
public enum class DiffField {
    Name,
    Role,
    Traits,
    Wants,
    Flaw,
    GoodAt,
    Speech,
    Says,
    Looks,
    Habit,
    Kind,
    Description,
    Premise,
    Tone,
    Setting,
    OwnLimits,
    Text,
}

/** What a proposal would change. */
public sealed interface Change {
    /** Someone new for the story's cast. */
    public data class AddPerson(val card: Character) : Change

    /** A person's card as written, [before] as it was when proposed. */
    public data class EditPerson(val before: Character, val after: Character) : Change

    public data class AddLore(val card: LoreCard) : Change

    public data class EditLore(val before: LoreCard, val after: LoreCard) : Change

    /** The card taken off; what the ledger holds of it stays. */
    public data class RemoveLore(val card: LoreCard) : Change

    public data class ReviseSetup(val before: SetupRevision, val after: SetupRevision) : Change

    /** A beat, the player's turn or the narrator's, in other words. */
    public data class RewriteBeat(val beat: BeatId, val before: String, val after: String) : Change
}

/** The lines of a card the assistant writes, each shown as its own field. How someone started is the ledger's. */
internal val CARD_LINES: Map<CharacterLine, DiffField> = linkedMapOf(
    CharacterLine.Name to DiffField.Name,
    CharacterLine.Role to DiffField.Role,
    CharacterLine.Personality to DiffField.Traits,
    CharacterLine.Wants to DiffField.Wants,
    CharacterLine.Flaw to DiffField.Flaw,
    CharacterLine.GoodAt to DiffField.GoodAt,
    CharacterLine.Speech to DiffField.Speech,
    CharacterLine.VoiceLine to DiffField.Says,
    CharacterLine.Appearance to DiffField.Looks,
    CharacterLine.Habit to DiffField.Habit,
)

private fun Change.diff(): List<DiffLine> = when (this) {
    is Change.AddPerson -> card.lines(null)
    is Change.EditPerson -> after.lines(before)
    is Change.AddLore -> card.lines(null)
    is Change.EditLore -> after.lines(before)
    is Change.RemoveLore -> listOf(DiffLine(DiffField.Name, card.name, null))
    is Change.ReviseSetup -> listOf(
        DiffLine(DiffField.Premise, before.premise, after.premise),
        DiffLine(DiffField.Tone, before.tone, after.tone),
        DiffLine(DiffField.Setting, before.setting, after.setting),
        DiffLine(DiffField.OwnLimits, before.limits.note, after.limits.note),
    ).changed()
    is Change.RewriteBeat -> listOf(DiffLine(DiffField.Text, before, after))
}

/** This card's lines that differ from [before], or all it has when it is new. */
private fun Character.lines(before: Character?): List<DiffLine> =
    CARD_LINES.map { (line, field) -> DiffLine(field, before?.get(line), this[line]) }.changed()

private fun LoreCard.lines(before: LoreCard?): List<DiffLine> = listOf(
    DiffLine(DiffField.Kind, before?.kind?.name, kind.name),
    DiffLine(DiffField.Name, before?.name, name),
    DiffLine(DiffField.Description, before?.description, description),
).changed()

private fun List<DiffLine>.changed(): List<DiffLine> =
    filter { it.before.orEmpty().ifBlank { null } != it.after.orEmpty().ifBlank { null } }
