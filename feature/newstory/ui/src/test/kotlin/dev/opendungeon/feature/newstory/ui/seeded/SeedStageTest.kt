package dev.opendungeon.feature.newstory.ui.seeded

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import dev.opendungeon.core.designsystem.PaperTheme
import dev.opendungeon.domain.drafting.Seed
import dev.opendungeon.domain.story.Register
import dev.opendungeon.feature.newstory.domain.seeded.SeedPart
import dev.opendungeon.feature.newstory.domain.seeded.SeededBody
import dev.opendungeon.feature.newstory.domain.seeded.SeededControls
import dev.opendungeon.feature.newstory.domain.seeded.SeededState
import dev.opendungeon.feature.newstory.domain.seeded.SeededStep
import dev.opendungeon.feature.newstory.domain.seeded.ShelfOption
import dev.opendungeon.feature.newstory.domain.seeded.Suggestions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The seed is what the player fills in, so it holds still; only the words for its blank roll. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class SeedStageTest {

    @get:Rule
    val compose = createComposeRule()

    private val sent = mutableListOf<SeededIntent>()
    private val words = listOf(
        "Host",
        "Bride",
        "Oldest guest",
        "Chef",
        "Vicar",
        "Uninvited cousin",
        "Gardener",
        "Late arrival",
        "Butler",
        "Sommelier",
        "Widow",
        "Twin",
    )
    private val seed = SeededBody.Seed(
        shelves = listOf(null, Register.Everyday, Register.AfterDark).mapIndexed { index, shelf ->
            ShelfOption(shelf, picked = index == 0)
        },
        genre = "Mystery",
        parts = listOf(
            SeedPart.Text("The "),
            SeedPart.Blank("who", Seed.Kind.Person, words = null, picked = true),
            SeedPart.Text(" at your dinner party has been poisoned, and the dessert was yours."),
        ),
        suggestions = Suggestions(
            blank = "who",
            kind = Seed.Kind.Person,
            words = words,
            chosen = null,
            pending = false,
            canSuggestMore = true,
        ),
        replacing = false,
    )

    private fun show() {
        compose.setContent {
            PaperTheme(darkTheme = true) {
                SeededScreen(
                    state = SeededUiState.Ready(
                        SeededState(
                            step = SeededStep.Seed,
                            progress = 0.25f,
                            body = seed,
                            controls = SeededControls(
                                canAdvance = false,
                                begins = false,
                                canRoll = true,
                                canStop = false,
                                takesOwnWords = true,
                            ),
                            writer = null,
                        ),
                    ),
                    notices = SnackbarHostState(),
                    onIntent = { sent += it },
                )
            }
        }
    }

    @Test
    fun `rolling the words leaves the sentence where it is`() {
        show()
        val sentence = compose.onNodeWithText("dinner").getBoundsInRoot()

        compose.onNodeWithText("CHEF").performTouchInput { swipeUp() }
        compose.onNodeWithText("CHEF").performTouchInput { swipeUp() }

        assertEquals(sentence, compose.onNodeWithText("dinner").getBoundsInRoot())
        compose.onNodeWithText("TWIN").assertIsDisplayed()
    }

    @Test
    fun `the shelves open from the top bar and pick from there`() {
        show()

        compose.onNodeWithText("Any").performClick()
        compose.onNodeWithText("After dark").performClick()

        assertEquals(listOf<SeededIntent>(SeededIntent.PickShelf(Register.AfterDark)), sent)
    }
}
