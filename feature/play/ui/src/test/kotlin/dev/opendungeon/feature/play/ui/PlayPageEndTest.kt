package dev.opendungeon.feature.play.ui

import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.designsystem.PaperTheme
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.StoryId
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

    private fun show(state: PlayState, hint: Refusal? = null) {
        compose.setContent {
            PaperTheme(darkTheme = false) {
                PlayScreen(
                    story = story,
                    state = PlayUiState(Play.Playing(state)),
                    hint = hint,
                    notices = SnackbarHostState(),
                    failures = failureMessages(),
                    onIntent = {},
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

        compose.onNodeWithText(text(R.string.play_continue)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.play_guide_button)).assertIsDisplayed()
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

    private companion object {
        const val BEATS = 12
    }
}
