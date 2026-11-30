package dev.opendungeon.feature.play.ui

import androidx.compose.ui.text.font.FontStyle
import kotlin.test.Test
import kotlin.test.assertEquals

class StoryMarksTest {

    private fun italics(text: String): List<String> = storyText(text).let { shown ->
        shown.spanStyles.filter { it.item.fontStyle == FontStyle.Italic }.map { shown.text.substring(it.start, it.end) }
    }

    @Test
    fun `an action shows in italics, without its asterisks`() {
        val shown = storyText("*Helga sets down the cup.* \"Not tonight.\"")

        assertEquals("Helga sets down the cup. \"Not tonight.\"", shown.text)
        assertEquals(listOf("Helga sets down the cup."), italics("*Helga sets down the cup.* \"Not tonight.\""))
    }

    @Test
    fun `an action still being written is italic up to where it stands`() {
        assertEquals(listOf("She turns"), italics("\"No.\" *She turns"))
    }

    @Test
    fun `text without actions is shown as written`() {
        assertEquals("The street is quiet.", storyText("The street is quiet.").text)
        assertEquals(emptyList(), italics("The street is quiet."))
    }
}
