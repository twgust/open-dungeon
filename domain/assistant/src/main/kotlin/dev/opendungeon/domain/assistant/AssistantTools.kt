package dev.opendungeon.domain.assistant

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ToolCall
import dev.opendungeon.domain.generation.ToolParameter
import dev.opendungeon.domain.generation.ToolParameterType
import dev.opendungeon.domain.generation.ToolSpec
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** The name each card field goes by in the tools, as the model writes it. */
internal val TOOL_FIELDS: Map<DiffField, String> = mapOf(
    DiffField.Name to "name",
    DiffField.Role to "role",
    DiffField.Traits to "traits",
    DiffField.Wants to "wants",
    DiffField.Flaw to "flaw",
    DiffField.GoodAt to "good_at",
    DiffField.Speech to "speech",
    DiffField.Says to "says",
    DiffField.Looks to "looks",
    DiffField.Habit to "habit",
)

/**
 * The tools the assistant proposes changes with, and what a call of one proposes. A call that does not hold up, by
 * naming nothing there is or changing nothing, proposes nothing: the model is told why, so it can try again.
 */
internal class AssistantTools(private val ids: IdGenerator) {

    val specs: List<ToolSpec> = listOf(
        ToolSpec(ADD_PERSON, "Propose someone new for the story's cast.", cardParameters()),
        ToolSpec(
            EDIT_PERSON,
            "Propose changes to a person's card. Fields left out stay as they are; an empty string clears one.",
            listOf(ToolParameter(PERSON, "Whose card: their handle, such as you or p1.", ToolParameterType.Text)) +
                cardParameters(),
        ),
        ToolSpec(ADD_LORE, "Propose a card for a place, thing, group or piece of lore.", loreParameters(edit = false)),
        ToolSpec(
            EDIT_LORE,
            "Propose changes to a lore card. Fields left out stay as they are.",
            listOf(cardHandle) + loreParameters(edit = true),
        ),
        ToolSpec(
            REMOVE_LORE,
            "Propose taking a lore card off. What the story made true of it stays in its record.",
            listOf(cardHandle),
        ),
        ToolSpec(
            REVISE_SETUP,
            "Propose changes to the story's setup, which the narrator follows from the next beat on. Fields left " +
                "out stay as they are; an empty string clears one.",
            listOf(
                optional(INSTRUCTIONS, "The narrator's whole system prompt: how the story is written and told, whole."),
                optional(ESSENTIALS, "What is always true of the story: its world, premise and what matters, whole."),
                optional(OWN_LIMITS, "The player's own limits on what the story shows, in their words."),
            ),
        ),
        ToolSpec(
            REWRITE_BEAT,
            "Propose new words for one of the beats shown, the player's turn or the narrator's, whole.",
            listOf(
                ToolParameter(BEAT, "Which beat: its handle, such as b3.", ToolParameterType.Text),
                ToolParameter(TEXT, "The beat's new text, all of it.", ToolParameterType.Text),
            ),
        ),
    )

    /** What [call] proposes in [frame], or why it proposes nothing. */
    fun propose(call: ToolCall, frame: AssistantFrame): Outcome<Change, String> {
        val args = argumentsOf(call.arguments) ?: return refuse("the arguments are not a JSON object")
        return when (call.tool) {
            ADD_PERSON -> addPerson(args)
            EDIT_PERSON -> editPerson(args, frame)
            ADD_LORE -> addLore(args)
            EDIT_LORE -> editLore(args, frame)
            REMOVE_LORE -> frame.loreOf(args).flatMapChange { Change.RemoveLore(it) }
            REVISE_SETUP -> reviseSetup(args, frame.setup)
            REWRITE_BEAT -> rewriteBeat(args, frame)
            else -> refuse("there is no tool called ${call.tool}")
        }
    }

    private fun addPerson(args: JsonObject): Outcome<Change, String> {
        val card = Character(CharacterId(ids.next())).written(args)
        return if (card.name == null && card.role == null) {
            refuse("someone new needs a name or a role")
        } else {
            Outcome.Success(Change.AddPerson(card))
        }
    }

    private fun editPerson(args: JsonObject, frame: AssistantFrame): Outcome<Change, String> {
        val handle = args.text(PERSON) ?: return refuse("say whose card, by handle: ${frame.people.keys.handles()}")
        val before = frame.people[handle.trim()]
            ?: return refuse("there is no person $handle; the people are ${frame.people.keys.handles()}")
        return changed(Change.EditPerson(before, before.written(args)))
    }

    private fun addLore(args: JsonObject): Outcome<Change, String> {
        val kind = kindOf(args.text(KIND)) ?: return refuse("the kind is one of ${KINDS.keys.joinToString()}")
        val card = LoreCard.of(LoreId(ids.next()), kind, args.text(NAME).orEmpty(), args.text(DESCRIPTION).orEmpty())
            ?: return refuse("a card needs a name")
        return Outcome.Success(Change.AddLore(card))
    }

    private fun editLore(args: JsonObject, frame: AssistantFrame): Outcome<Change, String> {
        val before = when (val found = frame.loreOf(args)) {
            is Outcome.Failure -> return found
            is Outcome.Success -> found.value
        }
        val kind = args.text(KIND)?.let {
            kindOf(it) ?: return refuse("the kind is one of ${KINDS.keys.joinToString()}")
        }
        val after = LoreCard.of(
            before.id,
            kind ?: before.kind,
            args.text(NAME) ?: before.name,
            args.text(DESCRIPTION) ?: before.description.orEmpty(),
        ) ?: return refuse("a card needs a name")
        return changed(Change.EditLore(before, after))
    }

    private fun reviseSetup(args: JsonObject, before: SetupRevision): Outcome<Change, String> {
        val after = SetupRevision(
            instructions = args.text(INSTRUCTIONS)?.let(StorySetup::instructions) ?: before.instructions,
            essentials = args.text(ESSENTIALS)?.let(StorySetup::essentials) ?: before.essentials,
            limits = before.limits.copy(
                note = args.text(OWN_LIMITS)?.let { it.cut(ContentLimits.MAX_NOTE_LENGTH).ifEmpty { null } }
                    ?: before.limits.note,
            ),
        )
        return changed(Change.ReviseSetup(before, after))
    }

    private fun rewriteBeat(args: JsonObject, frame: AssistantFrame): Outcome<Change, String> {
        val handle = args.text(BEAT) ?: return refuse("say which beat, by handle: ${frame.beats.keys.handles()}")
        val beat = frame.beats[handle.trim()]
            ?: return refuse("there is no beat $handle shown; the beats shown are ${frame.beats.keys.handles()}")
        val text = args.text(TEXT)?.cut(Story.MAX_BEAT_LENGTH)?.ifEmpty { null }
            ?: return refuse("a beat cannot be empty")
        return changed(Change.RewriteBeat(beat.id, beat.text, text))
    }

    /** This card with the fields [args] names written over it: an empty one clears, one left out stays. */
    private fun Character.written(args: JsonObject): Character = CARD_LINES.entries.fold(this) { card, (line, field) ->
        val text = args.text(TOOL_FIELDS.getValue(field)) ?: return@fold card
        card.with(line, text.cut(MAX_LINE_LENGTH))
    }

    private fun AssistantFrame.loreOf(args: JsonObject): Outcome<LoreCard, String> {
        val handle = args.text(CARD) ?: return refuse("say which card, by handle: ${lore.keys.handles()}")
        return lore[handle.trim()]?.let { Outcome.Success(it) }
            ?: refuse("there is no card $handle; the cards are ${lore.keys.handles()}")
    }

    private fun changed(change: Change): Outcome<Change, String> =
        if (change.diff().isEmpty()) refuse("that changes nothing") else Outcome.Success(change)

    private inline fun <T> Outcome<T, String>.flatMapChange(change: (T) -> Change): Outcome<Change, String> =
        when (this) {
            is Outcome.Failure -> this
            is Outcome.Success -> Outcome.Success(change(value))
        }

    private fun Change.diff(): List<DiffLine> = Proposal(ProposalId(0), this).diff

    private fun cardParameters(): List<ToolParameter> = listOf(
        optional(TOOL_FIELDS.getValue(DiffField.Name), "What they are called."),
        optional(TOOL_FIELDS.getValue(DiffField.Role), "What they are to the story, such as a disgraced smuggler."),
        optional(TOOL_FIELDS.getValue(DiffField.Traits), "Their personality, as traits separated by commas."),
        optional(TOOL_FIELDS.getValue(DiffField.Wants), "What they want."),
        optional(TOOL_FIELDS.getValue(DiffField.Flaw), "What gets in their way, in themselves."),
        optional(TOOL_FIELDS.getValue(DiffField.GoodAt), "What they are good at."),
        optional(TOOL_FIELDS.getValue(DiffField.Speech), "How they speak."),
        optional(TOOL_FIELDS.getValue(DiffField.Says), "A line they would say, in their own voice."),
        optional(TOOL_FIELDS.getValue(DiffField.Looks), "How they look, in a sentence or two."),
        optional(TOOL_FIELDS.getValue(DiffField.Habit), "A habit of theirs, and what sets it off."),
    )

    private fun loreParameters(edit: Boolean): List<ToolParameter> = listOf(
        ToolParameter(KIND, "One of ${KINDS.keys.joinToString()}.", ToolParameterType.Text, required = !edit),
        ToolParameter(NAME, "What it is called.", ToolParameterType.Text, required = !edit),
        optional(DESCRIPTION, "What it is and what matters about it, in a few sentences."),
    )

    private fun optional(name: String, description: String) =
        ToolParameter(name, description, ToolParameterType.Text, required = false)

    private fun refuse(reason: String): Outcome<Nothing, String> = Outcome.Failure(reason)

    companion object {
        const val ADD_PERSON = "add_person"
        const val EDIT_PERSON = "edit_person"
        const val ADD_LORE = "add_lore"
        const val EDIT_LORE = "edit_lore"
        const val REMOVE_LORE = "remove_lore"
        const val REVISE_SETUP = "revise_setup"
        const val REWRITE_BEAT = "rewrite_beat"

        private const val PERSON = "person"
        private const val CARD = "card"
        private const val KIND = "kind"
        private const val NAME = "name"
        private const val DESCRIPTION = "description"
        private const val INSTRUCTIONS = "instructions"
        private const val ESSENTIALS = "essentials"
        private const val OWN_LIMITS = "own_limits"
        private const val BEAT = "beat"
        private const val TEXT = "text"

        private val cardHandle = ToolParameter(CARD, "Which card: its handle, such as l1.", ToolParameterType.Text)

        /** Longest line of a card the assistant writes: a few sentences. */
        private const val MAX_LINE_LENGTH = 600

        private val KINDS = mapOf(
            "place" to LoreKind.Place,
            "thing" to LoreKind.Thing,
            "group" to LoreKind.Group,
            "lore" to LoreKind.Lore,
        )

        private fun kindOf(text: String?): LoreKind? = text?.trim()?.lowercase()?.let(KINDS::get)

        private fun Collection<String>.handles(): String = ifEmpty { listOf("none") }.joinToString()

        private fun String.cut(length: Int): String = trim().take(length).trim()

        /** [arguments] as a JSON object, an empty one for none; `null` when it is not one. */
        private fun argumentsOf(arguments: String): JsonObject? = try {
            Json.parseToJsonElement(arguments.ifBlank { "{}" }).jsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        /** The text under [key]: a string, or a number or flag as written; `null` when left out or null. */
        private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)
            ?.takeUnless { it is JsonNull }
            ?.content
    }
}
