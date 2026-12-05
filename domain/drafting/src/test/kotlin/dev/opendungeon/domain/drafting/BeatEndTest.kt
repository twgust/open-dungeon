package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.StoryStyle
import kotlin.test.Test
import kotlin.test.assertEquals

class BeatEndTest {

    private val window = WordWindow(min = 8, max = 12)

    private fun words(count: Int, word: String = "rain") = List(count) { word }.joinToString(" ")

    @Test
    fun `each length is a share of a screen`() {
        assertEquals(WordWindow(40, 55), WordWindow.of(StoryStyle.Length.Short))
        assertEquals(WordWindow(65, 85), WordWindow.of(StoryStyle.Length.Medium))
        assertEquals(WordWindow(130, 160), WordWindow.of(StoryStyle.Length.Long))
        assertEquals(listOf(50, 75, 145), StoryStyle.Length.entries.map { WordWindow.of(it).target })
    }

    @Test
    fun `a paragraph's end comes first, the last in the window`() {
        val text = "${words(4)}.\n\n${words(5)}.\n\n${words(6)}."

        assertEquals("${words(4)}.\n\n${words(5)}.", BeatEnd.within(text, window))
    }

    @Test
    fun `without one, a sentence's end, its closing quote kept`() {
        val text = "${words(5)}. \"${words(4)}!\" ${words(6)}."

        assertEquals("${words(5)}. \"${words(4)}!\"", BeatEnd.within(text, window))
    }

    @Test
    fun `without one, before a joining word, so the beat leads on`() {
        val text = "Then she dives into the shredded winter scarves and wedges herself into the one solid corner"

        assertEquals("Then she dives into the shredded winter scarves…", BeatEnd.within(text, window))
    }

    @Test
    fun `after a comma or a dash, without it, and an open quote is closed`() {
        val text = "\"Pick her up, put her on my face, face height is the best height for meeting"

        assertEquals("\"Pick her up, put her on my face…\"", BeatEnd.within(text, window))
    }

    @Test
    fun `with no break at all, after its last whole word in the window`() {
        assertEquals("${words(12)}…", BeatEnd.within(words(20), window))
    }

    @Test
    fun `a cut-off beat ends on its last whole sentence, before an earlier paragraph`() {
        val text = "${words(4)}.\n\n${words(4)}. ${words(3)}. And she"

        assertEquals("${words(4)}.\n\n${words(4)}. ${words(3)}.", BeatEnd.afterCutOff(text))
    }

    @Test
    fun `a cut-off beat that ends on a whole sentence is kept`() {
        assertEquals("${words(3)}.\"", BeatEnd.afterCutOff("${words(3)}.\""))
    }

    @Test
    fun `words are what the player reads, whitespace apart`() {
        assertEquals(3, BeatEnd.words(" one\n\ntwo  three "))
    }
}
