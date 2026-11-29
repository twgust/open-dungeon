package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BeatTest {

    private val once = Beat(BeatId("b"), Beat.Kind.Narration, "The key is cold.")

    @Test
    fun `a beat written once is its own only version`() {
        assertEquals(0 to 1, once.take to once.versions)
    }

    @Test
    fun `writing a beat again shows the new version and keeps every earlier one, each once`() {
        val twice = once.rewritten("The key is warm.")
        assertEquals(listOf("The key is cold.", "The key is warm."), twice.takes)
        assertEquals(1 to 2, twice.take to twice.versions)

        val same = twice.showing(0).rewritten("The key is warm.")
        assertEquals(twice.takes, same.takes, "a version written again is not kept twice")
        assertEquals("The key is warm.", same.text)
    }

    @Test
    fun `another version can be shown, and one that does not exist changes nothing`() {
        val twice = once.rewritten("The key is warm.")
        assertEquals("The key is cold.", twice.showing(0).text)
        assertEquals(twice, twice.showing(5))
    }

    @Test
    fun `an edit rewords the version shown, in its place`() {
        val thrice = once.rewritten("The key is warm.").rewritten("There is no key.").showing(1)

        val edited = thrice.edited("The key is hot.")

        assertEquals(listOf("The key is cold.", "The key is hot.", "There is no key."), edited.takes)
        assertEquals(1, edited.take)
        assertEquals(listOf("The key is cold.", "There is no key."), edited.edited("The key is cold.").takes)
        assertEquals("plain", once.edited("plain").text)
    }

    @Test
    fun `a beat cannot show a version it does not have`() {
        assertFailsWith<IllegalArgumentException> { once.copy(takes = listOf("a", "b")) }
        assertFailsWith<IllegalArgumentException> { once.copy(takes = listOf(once.text, once.text)) }
    }
}
