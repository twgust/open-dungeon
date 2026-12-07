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
    fun `a beat told twice is told by one passage, the player's own first, then an arc, then the longest`() {
        val short = passage("a", answer)
        val long = passage("z", turn, answer)
        val arc = Passage(PassageId("y"), listOf("Arc."), listOf(turn.id, answer.id), long.fingerprint, arc = true)
        val own = passage("x", answer, kept = true)

        assertEquals(listOf(long), Chronicle(listOf(short, long)).current(beats))
        assertEquals(listOf(short), Chronicle(listOf(short, long)).outdated(beats))
        assertEquals(listOf(arc), Chronicle(listOf(long, arc)).current(beats))
        assertEquals(listOf(own), Chronicle(listOf(arc, own)).current(beats))
        val (p1, p2) = listOf(passage("p1", opening), passage("p2", opening))
        assertEquals(listOf(p1), Chronicle(listOf(p2, p1)).current(beats))
    }

    @Test
    fun `the player's own passages are never set aside, even where they tell the same beat`() {
        val first = passage("a", answer, kept = true)
        val second = passage("b", turn, answer, kept = true)

        assertEquals(listOf(second, first), Chronicle(listOf(first, second)).current(beats))
    }

    @Test
    fun `an edit never tells a beat twice, but a passage rewritten over the same beats is kept`() {
        val read = passage("p", turn, answer)
        val chronicle = Chronicle(listOf(read))

        assertNull(chronicle.edited(listOf(passage("q", answer)), emptyList(), emptyList()))
        assertNull(Chronicle().edited(listOf(passage("q", turn), passage("r", turn, answer)), emptyList(), emptyList()))
        val rewritten = read.rewritten(listOf("You opened it."))
        assertEquals(Chronicle(listOf(rewritten)), chronicle.edited(listOf(rewritten), emptyList(), listOf(read)))
        val arc = Passage(PassageId("arc"), listOf("Arc."), read.beats, read.fingerprint, arc = true)
        assertEquals(Chronicle(listOf(arc)), chronicle.edited(listOf(arc), listOf(read.id), listOf(read)))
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
