package dev.opendungeon.feature.play.ui

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.designsystem.PaperTheme
import dev.opendungeon.domain.assistant.AssistantLine
import dev.opendungeon.domain.assistant.AssistantState
import dev.opendungeon.domain.assistant.Change
import dev.opendungeon.domain.assistant.Proposal
import dev.opendungeon.domain.assistant.ProposalId
import dev.opendungeon.domain.assistant.ProposalState
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The assistant says what it can change with its parts alone, and labels each change with the same part. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h1200dp") // tall enough that the whole conversation is laid out
class AssistantSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sent = mutableListOf<PlayIntent>()

    private val aiko = Character(CharacterId("c1"), role = "the courier", name = "Aiko", wants = "the last word")
    private val newcomer = Proposal(ProposalId(1), Change.AddPerson(aiko))
    private val rewritten = Proposal(
        ProposalId(2),
        Change.RewriteBeat(BeatId("b1"), "He smiles.", "He smiles, and does not mean it."),
        ProposalState.Applied,
    )

    private fun show(state: AssistantState) {
        compose.setContent {
            PaperTheme(darkTheme = false) {
                AssistantPanel(state, failureMessages(), onIntent = { sent += it })
            }
        }
    }

    private fun text(id: Int) = context.getString(id)

    @Test
    fun `an empty sheet shows the parts it can change and the line to ask on, and nothing to read`() {
        show(AssistantState())

        listOf(
            R.string.play_assistant_part_people,
            R.string.play_assistant_part_places,
            R.string.play_assistant_part_lore,
            R.string.play_assistant_part_setup,
            R.string.play_assistant_part_beats,
        ).forEach { compose.onNodeWithText(text(it)).assertIsDisplayed() }
        compose.onNodeWithText(text(R.string.play_assistant_ask)).assertIsDisplayed()
    }

    @Test
    fun `each change wears its part and the item it touches`() {
        show(
            AssistantState(
                lines = listOf(
                    AssistantLine.Proposed(rewritten.id),
                    AssistantLine.Player("someone cool, with a Japanese name"),
                    AssistantLine.Proposed(newcomer.id),
                ),
                proposals = listOf(newcomer, rewritten),
            ),
        )

        compose.onNodeWithText("+ ${text(R.string.play_assistant_part_people)}").assertIsDisplayed()
        compose.onAllNodesWithText("Aiko").assertCountEquals(1) // named once, on its label, not again as a field
        compose.onAllNodesWithText(text(R.string.play_assistant_part_beats)).assertCountEquals(2)
        compose.onNodeWithText(text(R.string.play_assistant_applied)).assertExists()

        compose.onNodeWithText(text(R.string.play_assistant_approve)).performClick()
        assertEquals(listOf<PlayIntent>(PlayIntent.Approve(newcomer.id)), sent)
    }
}
