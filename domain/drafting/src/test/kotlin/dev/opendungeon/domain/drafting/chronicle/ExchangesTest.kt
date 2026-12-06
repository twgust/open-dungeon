package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.story.Beat
import kotlin.test.Test
import kotlin.test.assertEquals

class ExchangesTest {

    private fun ids(exchanges: List<List<Beat>>) = exchanges.map { exchange -> exchange.map { it.id.value } }

    @Test
    fun `an exchange is a turn and what was written after it, settled once the next turn follows`() {
        val beats = listOf(opening("o"), turn("t1"), narration("n1"), turn("t2"), narration("n2"))

        assertEquals(listOf(listOf("o"), listOf("t1", "n1")), ids(Exchanges.settled(beats)))
    }

    @Test
    fun `the latest exchange waits, as its beat may still be written again`() {
        assertEquals(emptyList(), Exchanges.settled(listOf(opening("o"))))
        assertEquals(listOf(listOf("o")), ids(Exchanges.settled(listOf(opening("o"), turn("t")))))
    }

    @Test
    fun `turns in a row and beats written in a row go together, a long run cut every few beats`() {
        val beats = listOf(opening("o"), turn("t1"), turn("t2"), narration("n1"), narration("n2"), turn("t3")) +
            (1..Exchanges.MAX_BEATS + 1).map { narration("m$it") }

        assertEquals(
            listOf(listOf("o"), listOf("t1", "t2", "n1", "n2"), listOf("t3") + (1..5).map { "m$it" }),
            ids(Exchanges.settled(beats)),
        )
    }
}
