package dev.opendungeon.core.model

import kotlin.test.Test
import kotlin.test.assertEquals

class LegacySetupTest {

    @Test
    fun `each choice made is a labelled line, and the premise follows apart`() {
        assertEquals(
            "Genre: gothic, mystery\nTone: in a hush\nSetting: a salt town\n\nYou owe the wardens.",
            LegacySetup.essentials(
                listOf("gothic", " mystery "),
                null,
                "in a hush",
                "a salt town",
                "You owe the wardens. ",
            ),
        )
    }

    @Test
    fun `no choices make no essentials`() {
        assertEquals("", LegacySetup.essentials(emptyList(), " ", null, null, null))
        assertEquals("A premise alone.", LegacySetup.essentials(emptyList(), null, null, null, "A premise alone."))
    }
}
