package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.domain.story.PresetPart
import dev.opendungeon.domain.story.StoryId

/**
 * Where setting up a story stands: the four parts as they are, the screen the player is on, and what they can undo.
 * Everything a screen shows is here, already decided; a screen only draws it.
 */
public data class StartState(
    val parts: Parts,
    val screen: StartScreen = StartScreen.Overview,
    /** The last change the player can take back, until the next one or until it is dismissed. */
    val notice: Notice? = null,
    /** The model that writes the opening, by name; `null` while none is chosen. */
    val writer: String? = null,
    /** The opening being written once the player began, or why it could not be. */
    val beginning: Beginning? = null,
)

/** The four parts of a story, as the start page lists them. */
public data class Parts(
    val instructions: PresetPartText,
    val authorsNote: PresetPartText,
    val essentials: String,
    val cards: List<CardSummary>,
    val limits: ContentLimits,
)

/** A part that comes from presets: its words, and the preset it is, by name, or `null` when it is none. */
public data class PresetPartText(val text: String, val preset: String?)

/** A card as a list shows it: what it is of, its name, and the first thing it says. */
public data class CardSummary(val ref: CardRef, val kind: CardKind, val name: String, val line: String?)

/** Which card: a person's or a lore card's. */
public sealed interface CardRef {
    public data class Person(val id: CharacterId) : CardRef

    public data class Lore(val id: LoreId) : CardRef
}

/** What a card is of, as its list shows it. */
public enum class CardKind {
    You,
    Person,
    Place,
    Group,
    Thing,
    Lore,
    ;

    public companion object {
        public fun of(kind: LoreKind): CardKind = when (kind) {
            LoreKind.Place -> Place
            LoreKind.Group -> Group
            LoreKind.Thing -> Thing
            LoreKind.Lore -> Lore
        }
    }
}

/** The screen the player is on. */
public sealed interface StartScreen {
    /** The four parts and Begin. */
    public data object Overview : StartScreen

    /** One of the text parts, opened: its words, and for a part that comes from presets, the presets. */
    public data class PartOpen(val part: TextPart, val text: String, val presets: PresetChoice?) : StartScreen

    /** The story cards, and the blank templates a new one starts from. */
    public data class Cards(val cards: List<CardSummary>, val templates: List<CardTemplate.Kind>) : StartScreen

    /** How far the story may go. */
    public data class Limits(val limits: ContentLimits) : StartScreen

    /**
     * One text being edited in full: [text] as typed. [canSave] once it differs from what it was and makes sense
     * saved; [confirmingDiscard] while the player is asked whether to throw a change away.
     */
    public data class Editing(
        val target: EditTarget,
        val text: String,
        val canSave: Boolean,
        val canDelete: Boolean,
        val confirmingDiscard: Boolean = false,
    ) : StartScreen
}

/** The parts of a story that are one text each. */
public enum class TextPart(public val presets: PresetPart?) {
    Instructions(PresetPart.Instructions),
    AuthorsNote(PresetPart.AuthorsNote),
    Essentials(null),
}

/**
 * The presets a part can take: the one its words are, if any, then the app's and the player's own, apart, in the order
 * the menu lists them. [renaming] holds a rename of one of the player's own while its dialog is open.
 */
public data class PresetChoice(
    val selected: Preset?,
    val builtIn: List<Preset>,
    val own: List<Preset>,
    val renaming: Renaming? = null,
)

/** A rename of one of the player's presets: the name typed, and whether it can be saved. */
public data class Renaming(val preset: Preset, val name: String, val canSave: Boolean)

/** What is being edited, and what to call it while it is. */
public sealed interface EditTarget {
    /** A part's words, as the preset [basedOn] has them, by name; `null` when they are no preset's. */
    public data class Part(val part: TextPart, val basedOn: String?) : EditTarget

    /** A card: an existing one, or a new one from a template of [kind]. */
    public data class Card(val ref: CardRef?, val kind: CardKind) : EditTarget
}

/** A change just made that can be taken back. */
public sealed interface Notice {
    /** The words were saved as the player's own preset [name], made for the purpose. */
    public data class SavedAsPreset(val name: String) : Notice

    /** The words were saved, in the part and, when they are one of the player's own, in their preset. */
    public data object Saved : Notice

    /** The preset [name] was picked, its words in place of the part's. */
    public data class Picked(val name: String) : Notice

    /** The player's own preset [name] was deleted. */
    public data class DeletedPreset(val name: String) : Notice

    /** The card [name] was deleted. */
    public data class DeletedCard(val name: String) : Notice

    /** A change could not be stored, and was not made. */
    public data class NotSaved(val error: StorageError) : Notice
}

/** Writing the opening, once the player began. */
public sealed interface Beginning {
    /** The opening so far. */
    public data class Writing(val text: String) : Beginning

    /** It could not be written or stored; the draft is as it was. */
    public data class Failed(val error: StartFailure) : Beginning
}

/** What went wrong in a way the player should hear of. */
public sealed interface StartFailure {
    public data class Storage(val error: StorageError) : StartFailure

    public data class Drafting(val error: DraftingError) : StartFailure
}

/** How setting up ends. */
public sealed interface StartOutcome {
    /** The player left; the draft waits for them. */
    public data object Left : StartOutcome

    /** The story began, from the draft, which is gone. */
    public data class Begun(val story: StoryId) : StartOutcome

    /** The draft could not be read or made. */
    public data class Failed(val error: StorageError) : StartOutcome
}
