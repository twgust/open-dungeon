package dev.opendungeon.domain.story

import java.math.BigDecimal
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

    @Test
    fun `what writing a beat again cost is added to what its earlier versions did`() {
        val priced = once.copy(cost = BigDecimal("0.002"))
        assertEquals(BigDecimal("0.005"), priced.rewritten("The key is warm.", BigDecimal("0.003")).cost)
        assertEquals(BigDecimal("0.002"), priced.rewritten("The key is warm.").cost, "no price said adds nothing")
        assertEquals(BigDecimal("0.003"), once.rewritten("The key is warm.", BigDecimal("0.003")).cost)
        assertFailsWith<IllegalArgumentException> { once.copy(cost = BigDecimal("-1")) }
    }

    private val voiced = Telling(
        listOf(
            Told("You hold out the key."),
            Told("You wonder if she knows.", Hearers.You),
            Told("\"Keep it,\" Saga says.", speaker = Speaker.Person(CharacterId("saga")), opensParagraph = true),
        ),
    )

    @Test
    fun `a telling reads as the version it tells, each part joined as it was told`() {
        assertEquals("You hold out the key. You wonder if she knows.\n\n\"Keep it,\" Saga says.", voiced.text)
        assertEquals(listOf(Speaker.Person(CharacterId("saga"))), voiced.speakers)
    }

    @Test
    fun `each version keeps how it was told, and showing another shows its own`() {
        val first = once.copy(text = voiced.text, tellings = listOf(voiced))
        val again = first.rewritten("The key is warm.")

        assertEquals(null, again.telling, "a version written whole was told by nobody")
        assertEquals(voiced, again.showing(0).telling)
        val toldAgain = Telling(listOf(Told("The key is warm.")))
        assertEquals(toldAgain, first.rewritten("The key is warm.", telling = toldAgain).telling)
    }

    @Test
    fun `an edit forgets how the old words were told, since nobody knows who perceived the new ones`() {
        val told = once.copy(text = voiced.text, tellings = listOf(voiced))

        assertEquals(null, told.edited("You hold out the key.").telling)
        assertEquals(emptyList(), told.edited("You hold out the key.").tellings)
    }

    @Test
    fun `a telling only ever tells one of the beat's own versions`() {
        assertFailsWith<IllegalArgumentException> { once.copy(tellings = listOf(voiced)) }
        assertFailsWith<IllegalArgumentException> { once.rewritten("Other words.", telling = voiced) }
        assertFailsWith<IllegalArgumentException> { Told(" padded ") }
    }
}
