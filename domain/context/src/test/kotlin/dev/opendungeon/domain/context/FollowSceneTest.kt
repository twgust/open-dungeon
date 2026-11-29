package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FollowSceneTest {

    private val you = Character(CharacterId("alex"), name = "Alex")
    private val helga = Character(CharacterId("helga"), name = "Helga Berg")
    private val ferryman = Character(CharacterId("ferryman"), role = "the ferryman")
    private val id = StoryId("linden")
    private val opening = Beat(BeatId("b1"), Beat.Kind.Opening, "The ferry is late.")
    private val turn = Beat(BeatId("b2"), Beat.Kind.Turn, "I wait.")
    private val answer = Beat(BeatId("b3"), Beat.Kind.Narration, "Helga comes down the quay.")
    private val ledgers = InMemoryLedgers()

    private fun story(vararg beats: Beat) =
        Story(id, StorySetup(protagonist = you, cast = listOf(helga, ferryman)), beats.toList())

    private fun follow(story: Story) = DefaultFollowScene(DefaultStoryLedgers(InMemoryStories(story), ledgers))(id)

    private suspend fun scene(beat: Beat, present: Set<CharacterId>, time: String? = null) {
        val op = LedgerOp.Scene(
            OpId("scene-${beat.id.value}"),
            Source.Scraper(beat.id),
            beat.id,
            time?.let(::StoryTime),
            present,
        )
        ledgers.append(id, listOf(op))
    }

    private val helgaThere = ScenePerson(helga.id, "Helga Berg")
    private val ferrymanThere = ScenePerson(ferryman.id, "the ferryman")

    @Test
    fun `a story nothing was read of yet has told nothing of its scene`() = runTest {
        val scene = follow(story(opening)).first()

        assertFalse(scene.told)
        assertEquals(listOf(helgaThere, ferrymanThere), scene.cast)
    }

    @Test
    fun `the scene is the newest beat's, with its time, and nobody but those there`() = runTest {
        scene(opening, setOf(ferryman.id), time = "Dawn")
        scene(answer, setOf(helga.id), time = "Sunday noon")

        val scene = follow(story(opening, turn, answer)).first()

        assertEquals("Sunday noon", scene.time)
        assertEquals(listOf(helgaThere), scene.present)
        assertTrue(helga.id in scene)
        assertFalse(ferryman.id in scene)
    }

    @Test
    fun `until the newest beat is read, people stay where the last read scene left them`() = runTest {
        scene(opening, setOf(ferryman.id), time = "Dawn")

        val scene = follow(story(opening, turn, answer)).first()

        assertEquals("Dawn", scene.time)
        assertEquals(listOf(ferrymanThere), scene.present)
    }

    @Test
    fun `whoever speaks in the newest beat is there, read or not`() = runTest {
        val told = Telling(
            listOf(
                Told("Helga comes down the quay."),
                Told("\"Late,\" she says.", speaker = Speaker.Person(helga.id)),
            ),
        )
        val spoken = answer.copy(text = told.text, tellings = listOf(told))

        val scene = follow(story(opening, turn, spoken)).first()

        assertEquals(listOf(helgaThere), scene.present)
    }

    @Test
    fun `someone met in play is in the cast and can be in the scene`() = runTest {
        val oren = CharacterId("oren")
        ledgers.append(
            id,
            listOf(LedgerOp.Meet(OpId("meet-oren"), Source.Scraper(answer.id), answer.id, oren, "Oren", role = null)),
        )
        scene(answer, setOf(oren))

        val scene = follow(story(opening, turn, answer)).first()

        assertEquals(ScenePerson(oren, "Oren"), scene.cast.last())
        assertEquals(listOf(ScenePerson(oren, "Oren")), scene.present)
        assertEquals("Oren", scene.nameOf(oren))
    }
}
