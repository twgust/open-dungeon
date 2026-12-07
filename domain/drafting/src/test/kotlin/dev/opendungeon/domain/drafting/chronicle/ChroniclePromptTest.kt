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
            exchange = listOf(turn("t", "I take her to the hybrid store"), narration("n", "The clerk sighs.")),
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
        assertTrue((messages.first() as ChatMessage.System).text.startsWith("You keep the summary"))
    }

    @Test
    fun `the first read says the summary is empty`() {
        val text = user(ChroniclePrompt.read(StorySetup(), emptyList(), listOf(opening("o"))))

        assertTrue(text.startsWith("The summary so far: nothing yet."), text)
    }

    @Test
    fun `an answer's lines are read with or without markers, at most three`() {
        val answer = "Here they are:\n" +
            "- Gus took Slippa to the store: no time for two hybrids.\n" +
            "* Slippa broke both legs."

        assertEquals(
            listOf("Gus took Slippa to the store: no time for two hybrids.", "Slippa broke both legs."),
            ChroniclePrompt.linesOf(answer),
        )
        assertEquals(listOf("Named Slippa."), ChroniclePrompt.linesOf("Named Slippa."))
        assertEquals(listOf("a", "b", "c"), ChroniclePrompt.linesOf("1. a\n2. b\n3. c\n4. d"))
    }

    @Test
    fun `a lone dash, or saying nothing changed, is no lines, and an empty answer is no answer`() {
        assertEquals(emptyList(), ChroniclePrompt.linesOf("-"))
        assertEquals(emptyList(), ChroniclePrompt.linesOf("None."))
        assertNull(ChroniclePrompt.linesOf("  \n"))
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
        val text = user(ChroniclePrompt.read(setup, emptyList(), listOf(turn("t", "she trusts me", TurnMode.Think))))

        assertTrue("> You think, \"she trusts me\"" in text, text)
    }
}
