package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import kotlin.test.Test
import kotlin.test.assertEquals

class ActionTextTest {

    private val ilse = Character(CharacterId("ilse"), name = "Ilse")
    private val setup = StorySetup(cast = listOf(ilse))

    private fun turn(text: String, mode: TurnMode = TurnMode.Do) =
        ActionText.of(Beat(BeatId("t"), Beat.Kind.Turn, text, mode), setup)

    @Test
    fun `a Do is the player's attempt, in the second person`() {
        assertEquals("> You climb the wall.", turn("I climb the wall"))
        assertEquals("> You climb the wall.", turn("climb the wall"))
        assertEquals("> You look at your hands. You are shaking.", turn("I look at my hands. I am shaking."))
        assertEquals("> You tell her it was yours, and yours alone!", turn("I tell her it was mine, and mine alone!"))
        assertEquals("> You hand Ilse the key.", turn("hand Ilse the key"))
    }

    @Test
    fun `a Do keeps what it quotes, and says no You when it already names whom it is about`() {
        assertEquals("> You shout \"I am here!\" at the door.", turn("I shout \"I am here!\" at the door"))
        assertEquals("> Your sword glows.", turn("My sword glows"))
        assertEquals("> \"Run,\" you whisper.", turn("\"Run,\" I whisper."))
        assertEquals("> Ilse hands you the key.", turn("Ilse hands you the key"))
    }

    @Test
    fun `a Say is said aloud, or whispered to those it was said to alone`() {
        assertEquals("> You say, \"Not here.\"", turn("Not here.", TurnMode.Say))
        assertEquals("> You say, \"Not here,\" she says.", turn("\"Not here,\" she says.", TurnMode.Say))
        val whispered = Beat(
            BeatId("w"),
            Beat.Kind.Turn,
            "Not here.",
            TurnMode.Say,
            tellings = listOf(Telling(listOf(Told("Not here.", Hearers.Only(setOf(ilse.id)))))),
        )
        assertEquals("> You whisper to Ilse, \"Not here.\"", ActionText.of(whispered, setup))
    }

    @Test
    fun `a thought is marked as one, and story text and what a model wrote go as they are`() {
        assertEquals("> You think, \"She lies.\"", turn("She lies.", TurnMode.Think))
        assertEquals("The door gives way.", turn("The door gives way.", TurnMode.Story))
        assertEquals("Rain.", ActionText.of(Beat(BeatId("n"), Beat.Kind.Narration, "Rain."), setup))
    }
}
