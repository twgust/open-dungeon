package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class StoryTest {

    private val salt = Story(
        id = StoryId("salt"),
        setup = StorySetup(
            tone = Phrase.Offered("told in a hush"),
            setting = Phrase.Offered("a salt town"),
            premise = Phrase.Own("You owe the wardens."),
        ),
        beats = listOf(Beat(BeatId("b1"), Beat.Kind.Opening, "Rain."), Beat(BeatId("b2"), Beat.Kind.Turn, "I wait.")),
    )

    @Test
    fun `a revision takes the player's words, keeps what they left as it was, and marks the last beat`() {
        val revised = salt.revised(
            SetupRevision(
                premise = "  The wardens owe you. ",
                tone = "told in a hush",
                setting = " ",
                limits = ContentLimits(violence = ContentLimits.Violence.Offstage, note = "  "),
            ),
        )

        assertEquals(Phrase.Own("The wardens owe you."), revised.setup.premise)
        assertEquals(Phrase.Offered("told in a hush"), revised.setup.tone, "unchanged words keep their phrase")
        assertNull(revised.setup.setting, "blank words leave a choice out")
        assertEquals(ContentLimits(violence = ContentLimits.Violence.Offstage), revised.setup.limits)
        assertEquals(BeatId("b2"), revised.revisedAfter)
    }

    @Test
    fun `a revision that changes nothing leaves the story as it was`() {
        assertSame(salt, salt.revised(SetupRevision.of(salt.setup)))
    }
}
