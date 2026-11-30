package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.TurnMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class StallSceneTest {

    @Test
    fun `every bundled scene loads and becomes a story that ends on the narrator's beat`() {
        StallScene.BUNDLED.forEach { name ->
            val scene = assertNotNull(StallScene.bundled(name), name)
            val story = scene.story()

            assertEquals(name, scene.id)
            assertEquals(Beat.Kind.Opening, story.beats.first().kind)
            assertEquals(Beat.Kind.Narration, story.beats.last().kind)
            assertNotNull(story.setup.protagonist)
        }
    }

    @Test
    fun `the cell is seeded up to the prisoner breaking out, with the player unable to move`() {
        val story = requireNotNull(StallScene.bundled("cell")).story()

        val turn = story.beats.single { it.kind == Beat.Kind.Turn }
        assertEquals(TurnMode.Do, turn.mode)
        assertEquals("I try to step back, but my legs won't move. I can't move.", turn.text)
        assertEquals(ContentLimits.Violence.Felt, story.setup.limits.violence)
        assertEquals(listOf("Teodor Vrana", "Oskar Brask", "Ilse Varga"), story.setup.cast.map { it.name })
    }

    @Test
    fun `a scene that does not begin with an opening, or ends on a turn, is refused`() {
        val opening = StallScene.SeedBeat(StallScene.SeedKind.Opening, "It begins.")
        val turn = StallScene.SeedBeat(StallScene.SeedKind.Turn, "I wait.")
        val you = StallScene.Person("you", role = "a clerk")

        assertFailsWith<IllegalArgumentException> {
            StallScene("s", "S", "p", protagonist = you, seed = listOf(turn), player = "")
        }
        assertFailsWith<IllegalArgumentException> {
            StallScene("s", "S", "p", protagonist = you, seed = listOf(opening, turn), player = "")
        }
    }

    @Test
    fun `an unknown scene is not bundled`() {
        assertNull(StallScene.bundled("nowhere"))
    }
}
