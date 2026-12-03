package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.BuiltInPresets
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.PresetPart
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultStoryStartTest {

    private val drafts = InMemoryDrafts()
    private val presets = InMemoryPresets()
    private val opening = ScriptedOpening()
    private val begin = FakeBeginStory(drafts)
    private val drafter = FakeDrafter(storyteller)

    private val default = BuiltInPresets.default(PresetPart.Instructions)

    private fun TestScope.start(): StoryStart {
        val start = DefaultStoryStart(backgroundScope, drafts, presets, CountingIds(), opening, begin, drafter)
        start.open()
        runCurrent()
        return start
    }

    private fun TestScope.act(action: () -> Unit) {
        action()
        runCurrent()
    }

    private val StoryStart.now: StartState get() = checkNotNull(state.value)

    private val StoryStart.editing: StartScreen.Editing get() = assertIs(now.screen)

    private val StoryStart.part: StartScreen.PartOpen get() = assertIs(now.screen)

    @Test
    fun `a new story starts from the default presets and is stored at once`() = runTest {
        val start = start()

        assertEquals(PresetPartText(default.text, "Default"), start.now.parts.instructions)
        assertEquals(PresetPartText("", "None"), start.now.parts.authorsNote)
        assertEquals(StartScreen.Overview, start.now.screen)
        assertEquals(default.id, drafts.stored.instructionsPreset)
        assertEquals("Storyteller", start.now.writer)
    }

    @Test
    fun `a draft left open is resumed as it was`() = runTest {
        drafts.drafts.value = mapOf(DraftId("d") to StoryDraft(DraftId("d"), essentials = "Salt."))

        val start = start()

        assertEquals("Salt.", start.now.parts.essentials)
        assertEquals(PresetPartText("", null), start.now.parts.instructions)
    }

    @Test
    fun `a part opens to its words and the presets it can take, the app's apart from the player's`() = runTest {
        val mine = Preset(PresetId("mine"), PresetPart.Instructions, "Hush", "Quiet.", own = true)
        presets.presets.value = listOf(mine)
        val start = start()

        act { start.openPart(TextPart.Instructions) }

        val choice = checkNotNull(start.part.presets)
        assertEquals(default, choice.selected)
        assertEquals(BuiltInPresets.of(PresetPart.Instructions), choice.builtIn)
        assertEquals(listOf(mine), choice.own)

        act { start.back() }
        act { start.openPart(TextPart.Essentials) }
        assertNull(start.part.presets, "plot essentials are the story's own, never a preset")
    }

    @Test
    fun `save waits for a change, and saving the app's preset makes the player's own copy, which can be undone`() =
        runTest {
            val start = start()
            act { start.openPart(TextPart.Instructions) }
            act { start.edit() }

            assertEquals(EditTarget.Part(TextPart.Instructions, basedOn = "Default"), start.editing.target)
            assertFalse(start.editing.canSave)
            act { start.type(default.text + "  ") }
            assertFalse(start.editing.canSave, "spaces at the end are not kept, so they are no change")

            act { start.type(default.text + "\nNever rhyme.") }
            assertTrue(start.editing.canSave)
            act { start.save() }

            val copy = presets.presets.value.single()
            assertEquals("Default (1)", copy.name)
            assertEquals(default.text + "\nNever rhyme.", copy.text)
            assertEquals(copy, start.part.presets?.selected)
            assertEquals(copy.id, drafts.stored.instructionsPreset)
            assertEquals(Notice.SavedAsPreset("Default (1)"), start.now.notice)

            act { start.undo() }

            assertEquals(emptyList(), presets.presets.value)
            assertEquals(default.text, drafts.stored.instructions)
            assertEquals(default, start.part.presets?.selected)
            assertNull(start.now.notice)
        }

    @Test
    fun `saving the player's own preset changes it in place`() = runTest {
        val mine = Preset(PresetId("mine"), PresetPart.Instructions, "Hush", "Quiet.", own = true)
        presets.presets.value = listOf(mine)
        val start = start()
        act { start.openPart(TextPart.Instructions) }
        act { start.pick(mine.id) }

        act { start.edit() }
        act { start.type("Quieter.") }
        act { start.save() }

        assertEquals(listOf(mine.copy(text = "Quieter.")), presets.presets.value)
        assertEquals("Quieter.", drafts.stored.instructions)
        assertEquals(Notice.Saved, start.now.notice)
    }

    @Test
    fun `picking a preset takes its words, and undo gives the old ones back`() = runTest {
        val start = start()
        act { start.openPart(TextPart.AuthorsNote) }
        val horror = BuiltInPresets.of(PresetPart.AuthorsNote).first { it.name == "Horror" }

        act { start.pick(horror.id) }

        assertEquals(horror.text, start.part.text)
        assertEquals(Notice.Picked("Horror"), start.now.notice)
        act { start.undo() }
        assertEquals("", start.part.text)
        assertEquals("None", start.part.presets?.selected?.name)
    }

    @Test
    fun `cancelling a change asks first, and only a confirmed discard throws it away`() = runTest {
        val start = start()
        act { start.openPart(TextPart.Essentials) }
        act { start.edit() }

        act { start.type("Salt.") }
        act { start.cancel() }
        assertTrue(start.editing.confirmingDiscard)

        act { start.discard(confirmed = false) }
        assertEquals("Salt.", start.editing.text)
        assertFalse(start.editing.confirmingDiscard)

        act { start.cancel() }
        act { start.discard(confirmed = true) }
        assertEquals("", start.part.text)
        assertEquals("", drafts.stored.essentials)
    }

    @Test
    fun `leaving an unchanged text asks nothing`() = runTest {
        val start = start()
        act { start.openPart(TextPart.Essentials) }
        act { start.edit() }

        act { start.back() }

        assertIs<StartScreen.PartOpen>(start.now.screen)
    }

    @Test
    fun `a preset is renamed only to a name that is new and not taken`() = runTest {
        val hush = Preset(PresetId("hush"), PresetPart.Instructions, "Hush", "Quiet.", own = true)
        presets.presets.value = listOf(hush)
        val start = start()
        act { start.openPart(TextPart.Instructions) }
        act { start.rename(hush.id) }

        act { start.typeName("default") }
        assertEquals(false, start.part.presets?.renaming?.canSave, "the app's Default has that name")
        act { start.typeName(" Hush ") }
        assertEquals(false, start.part.presets?.renaming?.canSave)

        act { start.typeName(" Whisper ") }
        act { start.finishRename(confirmed = true) }

        assertEquals("Whisper", presets.presets.value.single().name)
        assertNull(start.part.presets?.renaming)
    }

    @Test
    fun `deleting the preset a part is keeps the part's words, and undo brings both back`() = runTest {
        val hush = Preset(PresetId("hush"), PresetPart.Instructions, "Hush", "Quiet.", own = true)
        presets.presets.value = listOf(hush)
        val start = start()
        act { start.openPart(TextPart.Instructions) }
        act { start.pick(hush.id) }

        act { start.deletePreset(hush.id) }

        assertEquals(emptyList(), presets.presets.value)
        assertEquals("Quiet.", drafts.stored.instructions)
        assertNull(drafts.stored.instructionsPreset)
        assertEquals(PresetPartText("Quiet.", null), start.now.parts.instructions)
        assertEquals(Notice.DeletedPreset("Hush"), start.now.notice)

        act { start.undo() }

        assertEquals(listOf(hush), presets.presets.value)
        assertEquals(hush.id, drafts.stored.instructionsPreset)
    }

    @Test
    fun `a new card starts from its blank template and is kept once it reads as one`() = runTest {
        val start = start()
        act { start.openCards() }
        assertEquals(CardTemplate.Kind.entries, assertIs<StartScreen.Cards>(start.now.screen).templates)

        act { start.newCard(CardTemplate.Kind.Place) }
        assertEquals(CardTemplate.of(CardTemplate.Kind.Place).text, start.editing.text)
        assertFalse(start.editing.canSave, "a blank template is no card")

        act { start.type("Name: The salt flats\nWhat it is: A dry sea") }
        act { start.save() }

        val card = drafts.stored.lore.single()
        assertEquals(LoreKind.Place, card.kind)
        assertEquals("The salt flats", card.name)
        val cards = assertIs<StartScreen.Cards>(start.now.screen).cards
        assertEquals(listOf("The salt flats"), cards.map { it.name })
    }

    @Test
    fun `the player's own card is offered only while there is none`() = runTest {
        val start = start()
        act { start.openCards() }
        act { start.newCard(CardTemplate.Kind.You) }
        act { start.type("Name: Ilse\nRole: a smuggler") }
        act { start.save() }

        assertEquals("Ilse", drafts.stored.protagonist?.name)
        val cards = assertIs<StartScreen.Cards>(start.now.screen)
        assertFalse(CardTemplate.Kind.You in cards.templates)
        assertEquals(CardKind.You, cards.cards.single().kind)
    }

    @Test
    fun `a deleted card can be brought back`() = runTest {
        val start = start()
        act { start.openCards() }
        act { start.newCard(CardTemplate.Kind.Person) }
        act { start.type("Name: Maren\nRole: keeper") }
        act { start.save() }
        val maren = assertIs<StartScreen.Cards>(start.now.screen).cards.single()

        act { start.editCard(maren.ref) }
        assertTrue(start.editing.canDelete)
        act { start.deleteCard() }

        assertEquals(emptyList(), drafts.stored.cast)
        assertEquals(Notice.DeletedCard("Maren"), start.now.notice)
        act { start.undo() }
        assertEquals(listOf("Maren"), drafts.stored.cast.map { it.name })
        assertEquals(CardRef.Person(CharacterId("id-2")), maren.ref)
    }

    @Test
    fun `a change that cannot be stored is not made, and says so`() = runTest {
        val start = start()
        act { start.openPart(TextPart.Essentials) }
        act { start.edit() }
        act { start.type("Salt.") }
        drafts.saves.count = 1

        act { start.save() }

        assertEquals(Notice.NotSaved(StorageError.Full), start.now.notice)
        assertEquals("", drafts.stored.essentials)
        assertEquals("Salt.", start.editing.text, "the words stay to save again")
    }

    @Test
    fun `limits are kept as set`() = runTest {
        val start = start()
        act { start.openLimits() }

        act { start.setLimits(ContentLimits(ContentLimits.Desire.Unspoken, note = "  no gore ")) }

        assertEquals(ContentLimits(ContentLimits.Desire.Unspoken, note = "no gore"), drafts.stored.limits)
        assertEquals(StartScreen.Limits(drafts.stored.limits), start.now.screen)
    }

    @Test
    fun `beginning writes the opening from the draft and begins the story with it`() = runTest {
        val start = start()
        act { start.begin() }
        val run = opening.last
        assertEquals(drafts.stored, run.draft)
        assertEquals(storyteller, run.model)

        run.writing("Rain")
        runCurrent()
        assertEquals(Beginning.Writing("Rain"), start.now.beginning)

        val outcome = backgroundScope.async { start.outcomes.first() }
        run.written("Rain falls.")
        runCurrent()

        assertEquals(StartOutcome.Begun(StoryId("story-1")), outcome.await())
        assertEquals("Rain falls.", begin.begun.single().second)
    }

    @Test
    fun `back while the opening is written stops it, and keeps the draft`() = runTest {
        val start = start()
        act { start.begin() }

        act { start.back() }

        assertTrue(opening.last.cancelled)
        assertNull(start.now.beginning)
        assertEquals(StartScreen.Overview, start.now.screen)
    }

    @Test
    fun `with no model chosen, nothing is written and the player hears why`() = runTest {
        drafter.model.value = null
        val start = start()

        act { start.begin() }

        assertEquals(Beginning.Failed(StartFailure.Drafting(DraftingError.NoModel)), start.now.beginning)
        assertTrue(opening.runs.isEmpty())
    }

    @Test
    fun `a story that cannot be stored stays a draft`() = runTest {
        val start = start()
        begin.fails.count = 1
        act { start.begin() }

        opening.last.written("Rain falls.")
        runCurrent()

        assertEquals(Beginning.Failed(StartFailure.Storage(StorageError.Full)), start.now.beginning)
        assertEquals(1, drafts.drafts.value.size)
    }
}
