package dev.opendungeon.feature.play.ui

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.designsystem.PaperTheme
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.SetupRevision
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
                    storyOverview = { parts, _ -> Column { parts() } },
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
        compose.onNodeWithContentDescription(text(R.string.play_forward)).assertDoesNotExist()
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

        compose.onNodeWithContentDescription(text(R.string.play_take_turn)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_forward)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_retry)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertDoesNotExist()
    }

    @Test
    fun `reading further up hides the turn, and the way back down returns to it`() {
        show(idle)

        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(BEATS / 2)

        compose.onNodeWithContentDescription(text(R.string.play_forward)).assertDoesNotExist()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription(text(R.string.play_forward)).assertIsDisplayed()
        compose.onNodeWithContentDescription(text(R.string.play_to_end)).assertDoesNotExist()
    }

    @Test
    fun `a guide is written in the turn's own field, one way at a time, and sends from Send`() {
        val guiding = idle.copy(
            composer = ComposerState(ComposerState.Kind.Guide, text = "She lies about the coins", maxLength = 500),
            secondary = Secondary.Cancel,
            primary = Primary.Submit(SubmitAction.SendGuide, enabled = true),
        )
        show(guiding)

        compose.onNodeWithText("She lies about the coins").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_mode_do)).performClick()
        compose.onNodeWithText(text(R.string.play_send)).performClick()

        assertEquals(listOf(PlayIntent.Cancel, PlayIntent.ChooseMode(TurnMode.Do), PlayIntent.Submit), sent)
    }

    @Test
    fun `holding Continue offers the narrator's ways on, and each acts at once`() {
        show(idle)

        compose.onNodeWithContentDescription(text(R.string.play_forward)).performTouchInput { longClick() }
        compose.onNodeWithText(text(R.string.play_narrate_happens)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Narrate(BeatLead.SomethingHappens)), sent)
        compose.onNodeWithText(text(R.string.play_narrate_happens)).assertDoesNotExist()
    }

    @Test
    fun `taking a turn opens one field, and how it is meant is picked over it`() {
        show(idle)
        val say = text(R.string.play_mode_say)
        compose.onNodeWithText(say).assertDoesNotExist()

        compose.onNodeWithContentDescription(text(R.string.play_take_turn)).performClick()
        compose.onNodeWithText(say).performClick()
        compose.onNodeWithText(text(R.string.play_guide_button)).performClick()

        assertEquals(listOf(PlayIntent.ChooseMode(TurnMode.Say), PlayIntent.OpenGuide), sent)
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
    fun `back and forward sit under the story, taking a beat back and going on, never bringing it back`() {
        show(idle.copy(rewindOffered = true))

        compose.onNodeWithContentDescription(text(R.string.play_rewind)).performClick()
        compose.onNodeWithContentDescription(text(R.string.play_forward)).performClick()

        assertEquals(listOf(PlayIntent.Rewind, PlayIntent.Advance), sent)
    }

    @Test
    fun `the story, the assistant and the settings wait behind one icon at the top`() {
        show(idle)
        compose.onNodeWithText(text(R.string.play_story)).assertDoesNotExist()

        compose.onNodeWithContentDescription(text(R.string.play_settings)).performClick()
        compose.onNodeWithText(text(R.string.play_assistant)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_settings_title)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_story)).performClick()

        compose.onNodeWithText(text(R.string.play_setup_instructions)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_setup_essentials)).assertIsDisplayed()
    }

    @Test
    fun `a story part opens on its own page, and only Keep revises the story`() {
        show(idle.copy(setup = SetupRevision("Pacing follows the situation.", "", ContentLimits())))
        compose.onNodeWithContentDescription(text(R.string.play_settings)).performClick()
        compose.onNodeWithText(text(R.string.play_story)).performClick()

        compose.onNodeWithText(text(R.string.play_setup_instructions)).performClick()
        compose.onNodeWithContentDescription(text(R.string.play_setup_keep)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(text(R.string.play_setup_instructions)).performTextReplacement("Slow.")
        compose.onNodeWithContentDescription(text(R.string.play_setup_keep)).performClick()

        assertEquals(
            listOf<PlayIntent>(
                PlayIntent.ReviseSetup(SetupRevision("Slow.", "", ContentLimits())),
            ),
            sent,
        )
    }

    @Test
    fun `an empty turn is never sent, Send waits until something is typed`() {
        show(idle)

        compose.onNodeWithContentDescription(text(R.string.play_take_turn)).performClick()

        compose.onNodeWithText(text(R.string.play_send)).assertIsNotEnabled()
    }

    @Test
    fun `a typed turn shows its field, and Send sends it`() {
        show(idle.copy(turn = idle.turn.copy(text = "Hello"), primary = Primary.Advance(sends = true)))

        compose.onNodeWithText(text(R.string.play_send)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Advance), sent)
    }

    @Test
    fun `Cancel puts a turn being written away`() {
        show(idle)

        compose.onNodeWithContentDescription(text(R.string.play_take_turn)).performClick()
        compose.onNodeWithText(text(R.string.play_cancel)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.TypeTurn("")), sent)
        compose.onNodeWithContentDescription(text(R.string.play_take_turn)).assertIsDisplayed()
    }

    @Test
    fun `Retry opens the sheet for writing the last beat again`() {
        show(idle.copy(retryOffered = true))

        compose.onNodeWithContentDescription(text(R.string.play_retry)).performClick()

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

        compose.onNodeWithText(text(R.string.play_rewrite)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_rewrite)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Submit), sent)
    }

    @Test
    fun `back waits, greyed, when there is nothing to take back, while forward always goes on`() {
        show(idle)

        compose.onNodeWithContentDescription(text(R.string.play_rewind)).assertIsNotEnabled()
        compose.onNodeWithContentDescription(text(R.string.play_forward)).performClick()

        assertEquals(listOf<PlayIntent>(PlayIntent.Advance), sent)
    }

    private companion object {
        const val BEATS = 12
    }
}
