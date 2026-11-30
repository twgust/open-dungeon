package dev.opendungeon.feature.play.ui

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.designsystem.PaperTheme
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.feature.play.domain.ComposerState
import dev.opendungeon.feature.play.domain.Play
import dev.opendungeon.feature.play.domain.PlayBeat
import dev.opendungeon.feature.play.domain.PlayState
import dev.opendungeon.feature.play.domain.Primary
import dev.opendungeon.feature.play.domain.Refusal
import dev.opendungeon.feature.play.domain.Secondary
import dev.opendungeon.feature.play.domain.SubmitAction
import dev.opendungeon.feature.play.domain.TurnField
import dev.opendungeon.feature.play.domain.Writing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals

/** The page shows only what the moment needs: Stop while a model writes, the turn at the end, a way back down above. */
@RunWith(RobolectricTestRunner::class)
class PlayPageEndTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val story = StoryId("linden")
    private val beats = (1..BEATS).map { n ->
        PlayBeat(
            BeatId("b$n"),
            Beat.Kind.Narration,
            "The ferry is late, and the quay is cold. ".repeat(6),
            PlayBeat.Look.Plain,
        )
    }
    private val idle = PlayState(
        story = story,
        beats = beats,
        writing = null,
        turn = TurnField(text = "", enabled = true, maxLength = 2000),
        guide = null,
        composer = null,
        retryOffered = false,
        status = null,
        secondary = Secondary.Guide(replacing = false, enabled = true),
        primary = Primary.Advance(sends = false),
    )
    private val writing = idle.copy(
        writing = Writing(again = false, text = "Helga comes down"),
        turn = idle.turn.copy(enabled = false),
        secondary = Secondary.Guide(replacing = false, enabled = false),
        primary = Primary.Stop,
    )

    private val sent = mutableListOf<PlayIntent>()

    private fun show(state: PlayState, hint: Refusal? = null) {
        compose.setContent {
            PaperTheme(darkTheme = false) {
                PlayScreen(
                    story = story,
                    state = PlayUiState(Play.Playing(state)),
                    hint = hint,
                    notices = SnackbarHostState(),
                    failures = failureMessages(),
                    onIntent = { sent += it },
                )
            }
        }
    }

    private fun text(id: Int) = context.getString(id)

    @Test
    fun `while a beat is written, Stop is all that shows under the story`() {
        show(writing)

        compose.onNodeWithText(text(R.string.play_stop)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_continue)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.play_guide_button)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.play_you)).assertDoesNotExist()
    }

    @Test
    fun `a tap refused while writing is said over Stop`() {
        show(writing, hint = Refusal.StopFirst)

        compose.onNodeWithText(text(R.string.play_stop_first)).assertIsDisplayed()
    }

    @Test
    fun `at the page's end the turn and its controls show, and nothing floats`() {
        show(idle)

        compose.onNodeWithText(text(R.string.play_take_turn)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_continue)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_retry)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertDoesNotExist()
    }

    @Test
    fun `reading further up hides the turn, and the way back down returns to it`() {
        show(idle)

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(BEATS / 2)

        compose.onNodeWithText(text(R.string.play_continue)).assertDoesNotExist()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertIsDisplayed().performClick()
        compose.onNodeWithText(text(R.string.play_continue)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertDoesNotExist()
    }

    @Test
    fun `an open note keeps its answers docked under it, with nothing floating`() {
        val guiding = idle.copy(
            composer = ComposerState(ComposerState.Kind.Guide, text = "", maxLength = 500),
            secondary = Secondary.Cancel,
            primary = Primary.Submit(SubmitAction.AddGuide, enabled = false),
        )
        show(guiding)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(BEATS / 2)

        compose.onNodeWithText(text(R.string.play_add_guide)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_cancel)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertDoesNotExist()
    }

    @Test
    fun `holding Continue offers the narrator's ways on, and each acts at once`() {
        show(idle)

        compose.onNodeWithText(text(R.string.play_continue)).performTouchInput { longClick() }
        compose.onNodeWithText(text(R.string.play_narrate_happens)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Narrate(BeatLead.SomethingHappens)), sent)
        compose.onNodeWithText(text(R.string.play_narrate_happens)).assertDoesNotExist()
    }

    @Test
    fun `taking a turn opens the field, with how it is meant at its start and the other ways only when asked for`() {
        show(idle)
        val say = text(R.string.play_mode_say)
        compose.onNodeWithText(text(R.string.play_you)).assertDoesNotExist()

        compose.onNodeWithText(text(R.string.play_take_turn)).performClick()
        compose.onNodeWithText(say).assertDoesNotExist()

        compose.onNodeWithContentDescription(context.getString(R.string.play_mode_change, text(R.string.play_mode_do)))
            .performClick()
        compose.onNodeWithText(say).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.ChooseMode(TurnMode.Say)), sent)
        compose.onNodeWithText(text(R.string.play_mode_think)).assertDoesNotExist()
    }

    @Test
    fun `a beat open for editing can be deleted in one tap`() {
        val editing = idle.copy(
            beats = beats.mapIndexed { i, beat -> if (i == 0) beat.copy(look = PlayBeat.Look.Editing) else beat },
            composer = ComposerState(ComposerState.Kind.Edit, text = beats[0].text, maxLength = 4000, deletable = true),
            secondary = Secondary.Cancel,
            primary = Primary.Submit(SubmitAction.Save, enabled = false),
        )
        show(editing)
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(BEATS)

        compose.onNodeWithText(text(R.string.play_delete_beat)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.DeleteBeat), sent)
    }

    @Test
    fun `rewind shows in the top bar when a beat can be taken back, and takes it back in one tap`() {
        show(idle.copy(rewindOffered = true))

        compose.onNodeWithContentDescription(text(R.string.play_rewind)).assertIsDisplayed().performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Rewind), sent)
    }

    @Test
    fun `a turn being written sends with Send, and Cancel puts it away`() {
        show(idle)

        compose.onNodeWithText(text(R.string.play_take_turn)).performClick()
        compose.onNodeWithText(text(R.string.play_cancel)).performClick()
        compose.onNodeWithText(text(R.string.play_take_turn)).performClick()
        compose.onNodeWithText(text(R.string.play_send)).performClick()

        assertEquals(listOf(PlayIntent.TypeTurn(""), PlayIntent.Advance), sent)
        compose.onNodeWithText(text(R.string.play_take_turn)).assertIsDisplayed()
    }

    @Test
    fun `Retry opens the sheet for writing the last beat again`() {
        show(idle.copy(retryOffered = true))

        compose.onNodeWithText(text(R.string.play_retry)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.OpenReason), sent)
    }

    @Test
    fun `writing it again asks on its own sheet, and Rewrite sends the direction`() {
        val rewriting = idle.copy(
            composer = ComposerState(ComposerState.Kind.Reason, text = "", maxLength = 500),
            secondary = Secondary.Cancel,
            primary = Primary.Submit(SubmitAction.Retry, enabled = true),
        )
        show(rewriting)

        compose.onNodeWithText(text(R.string.play_reason_help)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_rewrite)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Submit), sent)
    }

    @Test
    fun `rewind is not offered when nothing can be taken back`() {
        show(idle)

        compose.onNodeWithContentDescription(text(R.string.play_rewind)).assertDoesNotExist()
    }

    private companion object {
        const val BEATS = 12
    }
}
