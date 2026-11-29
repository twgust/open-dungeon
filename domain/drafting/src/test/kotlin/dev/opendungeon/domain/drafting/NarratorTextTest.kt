package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Told
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NarratorTextTest {

    @Test
    fun `prose is what everyone perceives, a marked passage is the player's character's alone`() {
        val text = NarratorText.read("The door opens. <you>You hope it is not him.</you> It is.", finished = true)

        assertEquals(
            listOf(Told("The door opens."), Told("You hope it is not him.", Hearers.You), Told("It is.")),
            text.parts,
        )
        assertNull(text.cue)
    }

    @Test
    fun `a cue ends what the narrator wrote, holds only a name, and says whether it stands on its own line`() {
        val inline = NarratorText.read(
            "Saga turns. [[Saga: you ask her about the knife]] She says no.",
            finished = true,
        )
        val ownLine = NarratorText.read("Saga turns.\n[[Saga]]", finished = true)

        assertEquals(listOf(Told("Saga turns.")), inline.parts)
        assertEquals("Saga", inline.cue)
        assertFalse(inline.cueOnOwnLine)
        assertTrue(ownLine.cueOnOwnLine)
    }

    @Test
    fun `while it writes, a mark begun but not finished is held back`() {
        listOf(
            "The door opens. <yo",
            "The door opens. </",
            "The door opens. [",
            "The door opens. [[Sa",
        ).forEach { raw ->
            assertEquals(listOf(Told("The door opens.")), NarratorText.read(raw, finished = false).parts, raw)
        }
        val open = NarratorText.read("The door opens. <you>You hope", finished = false)
        assertEquals(Told("You hope", Hearers.You), open.parts.last())
    }

    @Test
    fun `a cue with its brackets escaped is still a cue`() {
        val text = NarratorText.read("Pip looks up. \\[\\[Ingrid Harrow\\]\\]", finished = true)

        assertEquals("Ingrid Harrow", text.cue)
        assertEquals(listOf(Told("Pip looks up.")), text.parts)
    }

    @Test
    fun `a private mark written loosely still marks the passage`() {
        val text = NarratorText.read("The door opens. <You>You hope.</ you > It is.", finished = true)

        assertEquals(
            listOf(Told("The door opens."), Told("You hope.", Hearers.You), Told("It is.")),
            text.parts,
        )
    }

    @Test
    fun `paragraphs are kept, and a stray mark never reaches the page`() {
        val text = NarratorText.read("Rain.\n\nThunder.</you> Again.", finished = true, opensParagraph = true)

        assertEquals(
            listOf(Told("Rain.", opensParagraph = true), Told("Thunder. Again.", opensParagraph = true)),
            text.parts,
        )
    }

    @Test
    fun `a quote opened in the open stops the narration there, unless a cue came first`() {
        val double = NarratorText.read("Saga turns. \u201cNo,\u201d she says. [[Saga]]", finished = true)
        val single = NarratorText.read("Saga turns. 'No,' she says.", finished = true)
        val cueFirst = NarratorText.read("Saga turns. [[Saga]] \"No.\"", finished = true)

        assertEquals(listOf(Told("Saga turns.")), double.parts)
        assertTrue(double.quoted)
        assertNull(double.cue)
        assertEquals(listOf(Told("Saga turns.")), single.parts)
        assertTrue(single.quoted)
        assertFalse(cueFirst.quoted)
        assertEquals("Saga", cueFirst.cue)
    }

    @Test
    fun `apostrophes and quotes in a private passage do not stop it`() {
        val text = NarratorText.read(
            "Pip's tank hums. <you>'Don't,' you tell yourself.</you> It's late.",
            finished = true,
        )

        assertFalse(text.quoted)
        assertEquals(3, text.parts.size)
    }
}
