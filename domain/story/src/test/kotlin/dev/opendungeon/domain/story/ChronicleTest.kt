package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChronicleTest {

    private val opening = Beat(BeatId("b1"), Beat.Kind.Opening, "A moving box twitches in the hall.")
    private val turn = Beat(BeatId("b2"), Beat.Kind.Turn, "I open the box")
    private val answer = Beat(BeatId("b3"), Beat.Kind.Narration, "A rabbit hybrid, shaking, stares up at you.")
    private val beats = listOf(opening, turn, answer)

    private fun passage(
        id: String,
        vararg told: Beat,
        lines: List<String> = listOf("Line $id."),
        kept: Boolean = false,
    ) = Passage(PassageId(id), lines, told.map(Beat::id), Passage.fingerprintOf(told.toList()), kept = kept)

    @Test
    fun `passages read in story order, whatever order they were written in`() {
        val second = passage("p2", turn, answer)
        val first = passage("p1", opening)

        assertEquals(listOf(first, second), Chronicle(listOf(second, first)).current(beats))
    }

    @Test
    fun `a passage goes out of date when a beat it tells is reworded, and with any beat it tells taken out`() {
        val read = passage("p", turn, answer)
        val chronicle = Chronicle(listOf(read))

        val reworded = listOf(opening, turn, answer.edited("Nothing is in the box."))
        assertEquals(listOf(read), chronicle.outdated(reworded))
        assertEquals(listOf(read), chronicle.outdated(listOf(opening, turn)))
        assertTrue(chronicle.outdated(beats).isEmpty())
    }

    @Test
    fun `the player's own passage outlives rewording, but not its beats being taken out`() {
        val own = passage("p", turn, answer, kept = true)
        val chronicle = Chronicle(listOf(own))

        assertEquals(listOf(own), chronicle.current(listOf(opening, turn, answer.edited("Nothing is in the box."))))
        assertEquals(listOf(own), chronicle.outdated(listOf(opening, turn)))
    }

    @Test
    fun `an edit changes nothing unless what it expects is still there as it was`() {
        val read = passage("p", opening)
        val chronicle = Chronicle(listOf(read))
        val rewritten = read.rewritten(listOf("You found a rabbit hybrid."))

        assertEquals(Chronicle(listOf(rewritten)), chronicle.edited(listOf(rewritten), emptyList(), listOf(read)))
        assertNull(Chronicle(listOf(rewritten)).edited(listOf(read), emptyList(), listOf(read)))
        assertEquals(Chronicle(), chronicle.edited(emptyList(), listOf(read.id), emptyList()))
    }

    @Test
    fun `lines are one per line, trimmed, blank ones left out, and cut at a word when too long`() {
        val long = "word ".repeat(100).trim()

        val lines = Passage.linesOf("  Skippa found a rabbit.  \n\n Named Slippa.\n$long")

        assertEquals(listOf("Skippa found a rabbit.", "Named Slippa."), lines.take(2))
        assertTrue(lines[2].length <= Passage.MAX_LINE_LENGTH && lines[2].endsWith("word"))
        assertEquals(emptyList(), Passage.linesOf(" \n "))
    }

    @Test
    fun `the fingerprint follows the words and how a turn was meant`() {
        val said = turn.copy(mode = TurnMode.Say)

        assertEquals(Passage.fingerprintOf(listOf(turn)), Passage.fingerprintOf(listOf(turn.copy())))
        assertTrue(Passage.fingerprintOf(listOf(turn)) != Passage.fingerprintOf(listOf(said)))
    }

    @Test
    fun `a passage tells at least one beat, each once`() {
        assertFailsWith<IllegalArgumentException> { Passage(PassageId("p"), emptyList(), emptyList(), "") }
        assertFailsWith<IllegalArgumentException> {
            Passage(PassageId("p"), emptyList(), listOf(opening.id, opening.id), "")
        }
    }
}
