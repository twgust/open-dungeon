package dev.opendungeon.tools.continuity.scrape

import kotlin.test.Test
import kotlin.test.assertEquals

class SentencesTest {
    private val narration = "Mara pours the wine. \"Drink,\" she says! You alone see the phial… Kael looks away."

    @Test
    fun `sentences end at their stop, closing quotes included`() {
        val sentences = Sentences(narration)

        assertEquals(4, sentences.count)
        assertEquals(
            "[1] Mara pours the wine. [2] \"Drink,\" she says! [3] You alone see the phial… [4] Kael looks away.",
            sentences.numbered(),
        )
    }

    @Test
    fun `neighbouring sentences make one passage, the rest their own`() {
        val sentences = Sentences(narration)

        val passages = sentences.passages(listOf(4, 2, 3, 1).filter { it != 1 } + listOf())
        assertEquals(
            listOf("\"Drink,\" she says! You alone see the phial… Kael looks away."),
            passages.map(narration::substring),
        )
        assertEquals(
            listOf("Mara pours the wine.", "You alone see the phial…"),
            sentences.passages(listOf(3, 1)).map(narration::substring),
        )
    }
}
