package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.PresetId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Setting a story up from its four parts, AI instructions, author's note, plot essentials and story cards, and
 * beginning it. It owns every rule: what each screen shows, what can be saved, what a save does to presets, and what
 * can be taken back. The draft is stored after every change, so setting up survives the app being killed.
 *
 * Verbs that make no sense on the current screen are ignored.
 */
@Suppress("TooManyFunctions") // One verb per thing the player can do; grouping them would only hide that.
public interface StoryStart {
    /** Where setting up stands; `null` until the draft is read. */
    public val state: StateFlow<StartState?>

    public val outcomes: Flow<StartOutcome>

    /** Reads the open draft, or starts one from the default presets. */
    public fun open()

    /** Opens a text part from the overview. */
    public fun openPart(part: TextPart)

    public fun openCards()

    public fun openLimits()

    /** One screen up: from editing, as [cancel]; from the overview, leaves. */
    public fun back()

    /** Takes [preset]'s words for the open part. */
    public fun pick(preset: PresetId)

    /** Edits the open part's words in full. */
    public fun edit()

    public fun editCard(card: CardRef)

    /** Starts a new card from the blank template of [kind]. */
    public fun newCard(kind: CardTemplate.Kind)

    /** The text being edited, as typed so far. */
    public fun type(text: String)

    /**
     * Keeps the text being edited. A part's words saved from one of the app's presets become the player's own copy of
     * it, which the part then is; saved from one of the player's own, they change that preset too.
     */
    public fun save()

    /** Leaves editing; when something changed, asks first. */
    public fun cancel()

    /** Answers the question [cancel] asked: throw the change away, or keep editing. */
    public fun discard(confirmed: Boolean)

    /** Deletes the card being edited. */
    public fun deleteCard()

    /** Opens the rename dialog for the player's own [preset]. */
    public fun rename(preset: PresetId)

    public fun typeName(name: String)

    /** Keeps the name typed, or with [confirmed] false, closes the dialog without it. */
    public fun finishRename(confirmed: Boolean)

    /** Deletes the player's own [preset]. A part whose words it was keeps them. */
    public fun deletePreset(preset: PresetId)

    /** Takes back the change the notice is about. */
    public fun undo()

    public fun dismissNotice()

    public fun setLimits(limits: ContentLimits)

    /** Writes the opening from the four parts and begins the story. */
    public fun begin()

    public fun interface Factory {
        public fun create(scope: CoroutineScope): StoryStart
    }
}
