package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class StoryTest {

    private val salt = Story(
        id = StoryId("salt"),
        setup = StorySetup(
            instructions = "Write in a hush.",
            essentials = "A salt town. You owe the wardens.",
        ),
        beats = listOf(Beat(BeatId("b1"), Beat.Kind.Opening, "Rain."), Beat(BeatId("b2"), Beat.Kind.Turn, "I wait.")),
    )

    @Test
    fun `a revision takes the player's words, trimmed, and marks the last beat`() {
        val revised = salt.revised(
            SetupRevision(
                instructions = " ",
                essentials = "  A salt town. The wardens owe you. ",
                limits = ContentLimits(violence = ContentLimits.Violence.Offstage, note = "  "),
            ),
        )

        assertEquals("A salt town. The wardens owe you.", revised.setup.essentials)
        assertEquals("", revised.setup.instructions, "blank words leave the part empty")
        assertEquals(ContentLimits(violence = ContentLimits.Violence.Offstage), revised.setup.limits)
        assertEquals(BeatId("b2"), revised.revisedAfter)
    }

    @Test
    fun `a revision that changes nothing leaves the story as it was`() {
        assertSame(salt, salt.revised(SetupRevision.of(salt.setup)))
    }
}
