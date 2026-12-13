package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.TurnMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChroniclePromptTest {

    private val setup = StorySetup(
        protagonist = Character(CharacterId("you"), name = "Gus"),
        cast = listOf(Character(CharacterId("skippa"), name = "Skippa"), Character(CharacterId("x"), role = "a vet")),
    )

    private fun user(messages: List<ChatMessage>): String = (messages.last() as ChatMessage.User).text

    @Test
    fun `a read is given who is who, the latest lines and the exchange as the narrator reads it`() {
        val messages = ChroniclePrompt.read(
            setup,
            earlier = listOf("Skippa found a rabbit hybrid in a moving box."),
            part = listOf(turn("t", "I take her to the hybrid store"), narration("n", "The clerk sighs.")),
            most = 1,
        )

        assertEquals(
            """
            The player's character, "you": Gus.
            Others: Skippa.

            The summary so far, its latest lines:
            - Skippa found a rabbit hybrid in a moving box.

            The next part of the story:
            > You take her to the hybrid store.

            The clerk sighs.

            Write the lines this part adds.
            """.trimIndent(),
            user(messages),
        )
        val system = (messages.first() as ChatMessage.System).text
        assertTrue(system.startsWith("You keep the summary"))
        assertTrue("Write at most one line." in system, system)
    }

    @Test
    fun `a longer part may add more lines, and the ask says how many`() {
        val system = (
            ChroniclePrompt.read(
                setup,
                emptyList(),
                listOf(opening("o")),
                most = 3,
            ).first() as ChatMessage.System
        )

        assertTrue("Write at most 3 lines." in system.text, system.text)
    }

    @Test
    fun `a read the player asked for says they just saw something significant`() {
        val asked = ChroniclePrompt.read(setup, emptyList(), listOf(opening("o")), most = 1, marked = true)
        val unasked = ChroniclePrompt.read(setup, emptyList(), listOf(opening("o")), most = 1)
        val system = (asked.first() as ChatMessage.System).text

        assertTrue("just saw something significant happen" in system, system)
        assertTrue("Many parts add none." in (unasked.first() as ChatMessage.System).text)
    }

    @Test
    fun `a fold is given the lines before the run, so it never says them again`() {
        val text = user(ChroniclePrompt.fold(setup, earlier = listOf("Gus moved in."), lines = listOf("a", "b")))

        assertEquals(
            """
            The player's character, "you": Gus.
            Others: Skippa.

            The summary before them:
            - Gus moved in.

            The lines to condense, oldest first:
            - a
            - b

            Condense them into one line.
            """.trimIndent(),
            text,
        )
    }

    @Test
    fun `the first read says the summary is empty`() {
        val text = user(ChroniclePrompt.read(StorySetup(), emptyList(), listOf(opening("o")), most = 1))

        assertTrue(text.startsWith("The summary so far: nothing yet."), text)
    }

    @Test
    fun `an answer's lines are read with or without markers, at most as many as asked`() {
        val answer = "Here they are:\n" +
            "- Gus took Slippa to the store: no time for two hybrids.\n" +
            "* Slippa broke both legs."

        assertEquals(
            listOf("Gus took Slippa to the store: no time for two hybrids.", "Slippa broke both legs."),
            ChroniclePrompt.linesOf(answer, most = 3),
        )
        assertEquals(listOf("Named Slippa."), ChroniclePrompt.linesOf("Named Slippa.", most = 1))
        assertEquals(listOf("a", "b", "c"), ChroniclePrompt.linesOf("1. a\n2. b\n3. c\n4. d", most = 3))
        assertEquals(listOf("a"), ChroniclePrompt.linesOf("1. a\n2. b", most = 1))
    }

    @Test
    fun `a lone dash, or saying nothing changed, is no lines, and an empty answer is no answer`() {
        assertEquals(emptyList(), ChroniclePrompt.linesOf("-", most = 1))
        assertEquals(emptyList(), ChroniclePrompt.linesOf("None.", most = 1))
        assertNull(ChroniclePrompt.linesOf("  \n", most = 1))
    }

    @Test
    fun `a fold's answer is its first line, unwrapped`() {
        assertEquals("Slippa came home lame.", ChroniclePrompt.lineOf("\n\"Slippa came home lame.\"\nMore."))
        assertNull(ChroniclePrompt.lineOf(" "))
    }

    @Test
    fun `a fold's answer that is only quotes around spaces is no answer, not a crash`() {
        assertNull(ChroniclePrompt.lineOf("\"  \""))
        assertEquals("Gus left.", ChroniclePrompt.lineOf("\"  \"\n\"Gus left.\""))
    }

    @Test
    fun `what was thought reads as the narrator reads it`() {
        val text =
            user(ChroniclePrompt.read(setup, emptyList(), listOf(turn("t", "she trusts me", TurnMode.Think)), most = 1))

        assertTrue("> You think, \"she trusts me\"" in text, text)
    }
}
