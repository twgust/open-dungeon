package dev.opendungeon.feature.newstory.ui.start

import app.cash.turbine.test
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.newstory.domain.CardRef
import dev.opendungeon.feature.newstory.domain.Parts
import dev.opendungeon.feature.newstory.domain.PresetPartText
import dev.opendungeon.feature.newstory.domain.StartOutcome
import dev.opendungeon.feature.newstory.domain.StartState
import dev.opendungeon.feature.newstory.domain.StoryStart
import dev.opendungeon.feature.newstory.domain.TextPart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class StartViewModelTest {

    /** Records every verb by name, and hands out the state and outcomes the test sets. */
    private class RecordingStart : StoryStart {
        val calls = mutableListOf<String>()
        override val state = MutableStateFlow<StartState?>(null)
        val outcomeChannel = Channel<StartOutcome>(Channel.UNLIMITED)
        override val outcomes = outcomeChannel.receiveAsFlow()

        private fun record(call: String) {
            calls += call
        }

        override fun open() = record("open")

        override fun openPart(part: TextPart) = record("openPart($part)")

        override fun openCards() = record("openCards")

        override fun openLimits() = record("openLimits")

        override fun back() = record("back")

        override fun pick(preset: PresetId) = record("pick(${preset.value})")

        override fun edit() = record("edit")

        override fun editCard(card: CardRef) = record("editCard($card)")

        override fun newCard(kind: CardTemplate.Kind) = record("newCard($kind)")

        override fun type(text: String) = record("type($text)")

        override fun save() = record("save")

        override fun cancel() = record("cancel")

        override fun discard(confirmed: Boolean) = record("discard($confirmed)")

        override fun deleteCard() = record("deleteCard")

        override fun rename(preset: PresetId) = record("rename(${preset.value})")

        override fun typeName(name: String) = record("typeName($name)")

        override fun finishRename(confirmed: Boolean) = record("finishRename($confirmed)")

        override fun deletePreset(preset: PresetId) = record("deletePreset(${preset.value})")

        override fun undo() = record("undo")

        override fun dismissNotice() = record("dismissNotice")

        override fun setLimits(limits: ContentLimits) = record("setLimits(${limits.desire})")

        override fun begin() = record("begin")
    }

    private val start = RecordingStart()
    private val viewModel by lazy { StartViewModel { _: CoroutineScope -> start } }

    private val ready = StartState(
        Parts(PresetPartText("", null), PresetPartText("", null), "", emptyList(), ContentLimits()),
    )

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `every intent is the verb of the same name, and nothing more`() {
        val intents = listOf(
            StartIntent.Open,
            StartIntent.OpenPart(TextPart.Essentials),
            StartIntent.OpenCards,
            StartIntent.OpenLimits,
            StartIntent.Back,
            StartIntent.Pick(PresetId("p")),
            StartIntent.Edit,
            StartIntent.EditCard(CardRef.Lore(LoreId("l"))),
            StartIntent.NewCard(CardTemplate.Kind.Place),
            StartIntent.Type("Salt."),
            StartIntent.Save,
            StartIntent.Cancel,
            StartIntent.Discard(confirmed = true),
            StartIntent.DeleteCard,
            StartIntent.Rename(PresetId("p")),
            StartIntent.TypeName("Hush"),
            StartIntent.FinishRename(confirmed = false),
            StartIntent.DeletePreset(PresetId("p")),
            StartIntent.Undo,
            StartIntent.DismissNotice,
            StartIntent.SetLimits(ContentLimits(ContentLimits.Desire.Unspoken)),
            StartIntent.Begin,
        )

        intents.forEach(viewModel::onIntent)

        assertEquals(
            listOf(
                "open",
                "openPart(Essentials)",
                "openCards",
                "openLimits",
                "back",
                "pick(p)",
                "edit",
                "editCard(Lore(id=LoreId(value=l)))",
                "newCard(Place)",
                "type(Salt.)",
                "save",
                "cancel",
                "discard(true)",
                "deleteCard",
                "rename(p)",
                "typeName(Hush)",
                "finishRename(false)",
                "deletePreset(p)",
                "undo",
                "dismissNotice",
                "setLimits(Unspoken)",
                "begin",
            ),
            start.calls,
        )
    }

    @Test
    fun `the state shows once the draft is read`() {
        assertEquals(StartUiState.Loading, viewModel.state.value)

        start.state.value = ready

        assertEquals(StartUiState.Ready(ready), viewModel.state.value)
    }

    @Test
    fun `outcomes become navigation, and a draft that cannot be read is said so`() = runTest {
        viewModel.effects.test {
            start.outcomeChannel.send(StartOutcome.Begun(StoryId("s")))
            assertEquals(StartEffect.Begin(StoryId("s")), awaitItem())
            start.outcomeChannel.send(StartOutcome.Left)
            assertEquals(StartEffect.Leave, awaitItem())
            viewModel.onIntent(StartIntent.ChooseModel)
            assertEquals(StartEffect.OpenModels, awaitItem())
        }
        start.outcomeChannel.send(StartOutcome.Failed(StorageError.Full))
        assertEquals(StartUiState.Unreadable(StorageError.Full), viewModel.state.value)
    }
}
