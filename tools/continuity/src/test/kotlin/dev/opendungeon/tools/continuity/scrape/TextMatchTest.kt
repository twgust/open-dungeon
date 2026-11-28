package dev.opendungeon.tools.continuity.scrape

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TextMatchTest {

    private val story = "Saga drops her voice. ‘Her real name is Greta Holm… from Tromsø.’  She grins."

    @Test
    fun `straight quotes, plain ellipses and single spaces find the passage as the story spells it`() {
        val range = TextMatch.locate(story, "'Her real name is Greta Holm... from Tromsø.' She grins.")

        assertEquals("‘Her real name is Greta Holm… from Tromsø.’  She grins.", range?.let(story::substring))
    }

    @Test
    fun `a retold passage is not the passage`() {
        assertNull(TextMatch.locate(story, "Saga whispers that Oriel is really Greta Holm."))
        assertNull(TextMatch.locate(story, "   "))
    }
}
