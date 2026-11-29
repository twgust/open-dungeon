package dev.opendungeon.domain.assistant

import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Story

/**
 * The story as the assistant sees it for one request, everything under a short handle the model names it by: "you"
 * for the protagonist, p1… for the rest of the cast, l1… for lore cards and b1… for beats. Handles hold for the
 * request: a story that changes meanwhile is seen afresh by the next one, and approving checks what changed.
 */
internal class AssistantFrame(read: StoryLedger) {
    val story: Story = read.story

    /** Those of the cast met in play, with no card of their own yet. */
    val met: Set<CharacterId> = read.met

    val people: Map<String, Character> = buildMap {
        story.setup.protagonist?.let { put(YOU, it.card()) }
        story.setup.cast.forEachIndexed { i, person -> put("p${i + 1}", person.card()) }
    }

    val lore: Map<String, LoreCard> = story.setup.lore.withIndex().associate { (i, card) -> "l${i + 1}" to card }

    /** The latest beats, the only ones the assistant reads or rewrites. */
    val beats: Map<String, Beat> = story.beats.withIndex().toList().takeLast(SHOWN_BEATS)
        .associate { (i, beat) -> "b${i + 1}" to beat }

    val setup: SetupRevision = SetupRevision.of(story.setup)

    /** What the model is told for this request: what it is for, and the story as it stands. */
    fun prompt(proposals: List<Proposal>): String = buildString {
        appendLine(SYSTEM)
        appendLine()
        appendLine("The story's setup:")
        appendLine("- premise: ${setup.premise.orNone()}")
        appendLine("- tone: ${setup.tone.orNone()}")
        appendLine("- setting: ${setup.setting.orNone()}")
        appendLine("- the player's own limits: ${setup.limits.note.orNone()}")
        appendLine()
        appendLine("People (handle: card):")
        if (people.isEmpty()) appendLine("- none yet")
        people.forEach { (handle, card) ->
            appendLine("- $handle${if (handle == YOU) " (the protagonist)" else ""}: ${card.describe()}")
        }
        appendLine()
        appendLine("Places, things, groups and lore (handle: card):")
        if (lore.isEmpty()) appendLine("- none yet")
        lore.forEach { (handle, card) ->
            appendLine(
                "- $handle: ${card.kind.name.lowercase()}, ${card.name}${card.description?.let {
                    " — $it"
                }.orEmpty()}",
            )
        }
        appendLine()
        val earlier = story.beats.size - beats.size
        appendLine(
            if (earlier >
                0
            ) {
                "The latest beats ($earlier earlier ones are not shown):"
            } else {
                "The story so far, beat by beat:"
            },
        )
        beats.forEach { (handle, beat) -> appendLine("[$handle, ${beat.kind.describe()}]\n${beat.text}") }
        if (proposals.isNotEmpty()) {
            appendLine()
            appendLine("Changes proposed earlier in this conversation:")
            proposals.forEach { appendLine("- change ${it.id.value}: ${it.change.summary()}, ${it.state.describe()}") }
        }
    }.trimEnd()

    private fun Character.describe(): String = CARD_LINES.mapNotNull { (line, field) ->
        this[line]?.let { "${TOOL_FIELDS.getValue(field)}: $it" }
    }.joinToString("; ").ifEmpty { "(an empty card)" }

    private fun Beat.Kind.describe() = when (this) {
        Beat.Kind.Opening -> "the opening"
        Beat.Kind.Turn -> "the player's turn"
        Beat.Kind.Narration -> "the narrator"
    }

    private fun ProposalState.describe() = when (this) {
        ProposalState.Pending -> "waiting for the player"
        ProposalState.Applied -> "approved and made"
        ProposalState.Rejected -> "rejected by the player"
        ProposalState.Outdated -> "not made: the story changed first"
    }

    private fun String?.orNone() = this?.takeIf(String::isNotBlank) ?: "(none)"

    companion object {
        const val YOU = "you"

        const val SHOWN_BEATS = 8

        val SYSTEM =
            """
            You help the player of an interactive story change it from outside the story: its people's cards, its
            places, things and lore, its setup, and the words of its latest beats. You do not write the story on;
            the narrator does that. Ask yourself what the player wants, then propose it with the tools: each call
            proposes one change, which the player sees as a diff and approves or rejects. Nothing is written until
            they approve, so propose rather than ask, and make the change whole: a new person gets a name, a role
            and enough of a card to play. Keep to what the player asked; do not tidy up what they did not mention.
            Refer to people and cards by their handles. When you are done, say in a sentence or two what you
            proposed, in plain words, without the handles.
            """.trimIndent().replace("\n", " ")
    }
}

/** How a change reads in a line, to the model and in the conversation it is told. */
internal fun Change.summary(): String = when (this) {
    is Change.AddPerson -> "add ${card.called()} to the cast"
    is Change.EditPerson -> "edit ${before.called()}'s card"
    is Change.AddLore -> "add the card ${card.name}"
    is Change.EditLore -> "edit the card ${before.name}"
    is Change.RemoveLore -> "remove the card ${card.name}"
    is Change.ReviseSetup -> "revise the setup"
    is Change.RewriteBeat -> "rewrite a beat"
}

private fun Character.called(): String = name ?: role ?: "someone"
