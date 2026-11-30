package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import kotlin.test.Test
import kotlin.test.assertEquals

class ChooseRespondersTest {

    private val choose = DefaultChooseResponders()

    private val helga = Character(CharacterId("helga"), role = "the neighbour", name = "Helga Berg")
    private val pip = Character(CharacterId("pip"), name = "Pip")
    private val oren = Character(CharacterId("oren"), role = "the postman", name = "Oren")
    private val people = listOf(helga, pip, oren)

    private val said = Telling(listOf(Told("\"Who's there?\"", speaker = Speaker.Person(pip.id))))
    private val story = Story(
        id = StoryId("linden"),
        setup = StorySetup(cast = people),
        beats = listOf(
            Beat(BeatId("b1"), Beat.Kind.Opening, "Sunday on Linden Row."),
            Beat(BeatId("b2"), Beat.Kind.Narration, said.text, tellings = listOf(said)),
        ),
    )

    private fun turn(text: String, style: StoryStyle = StoryStyle()) = story.copy(
        beats = story.beats + Beat(BeatId("b3"), Beat.Kind.Turn, text, TurnMode.Say),
        style = style,
    )

    private fun chosen(story: Story, present: Set<CharacterId> = people.map { it.id }.toSet(), cued: Speaker? = null) =
        choose(BeatScene(story, story.beats.size, people, present, cued))

    @Test
    fun `whom the turn names answers it`() {
        assertEquals(listOf(Speaker.Person(helga.id)), chosen(turn("Morning, Helga!")))
    }

    @Test
    fun `a role names someone as well as a name does`() {
        assertEquals(listOf(Speaker.Person(oren.id)), chosen(turn("Has the postman been?")))
    }

    @Test
    fun `everyone the turn names answers, though the player wants little talk`() {
        assertEquals(
            listOf(Speaker.Person(helga.id), Speaker.Person(pip.id)),
            chosen(turn("Helga, Pip, come here.", StoryStyle(dialogue = StoryStyle.Dialogue.Sparse))),
        )
    }

    @Test
    fun `with nobody named, whoever spoke last answers`() {
        assertEquals(listOf(Speaker.Person(pip.id)), chosen(turn("It's only me.")))
    }

    @Test
    fun `whom the narration cued comes first`() {
        val stranger = Speaker.Unnamed("a stranger")
        assertEquals(
            listOf(stranger, Speaker.Person(helga.id)),
            chosen(turn("Morning, Helga!", StoryStyle(dialogue = StoryStyle.Dialogue.Rich)), cued = stranger),
        )
    }

    @Test
    fun `with much talk, two answer`() {
        assertEquals(
            listOf(Speaker.Person(pip.id), Speaker.Person(helga.id)),
            chosen(turn("It's only me.", StoryStyle(dialogue = StoryStyle.Dialogue.Rich))),
        )
    }

    @Test
    fun `nobody answers from outside the scene, and nobody is there to answer an empty one`() {
        assertEquals(listOf(Speaker.Person(oren.id)), chosen(turn("Morning, Helga!"), present = setOf(oren.id)))
        assertEquals(emptyList(), chosen(turn("Morning, Helga!"), present = emptySet()))
    }
}
