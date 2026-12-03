package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PresetTest {

    @Test
    fun `a copy is numbered from one, past the names taken`() {
        assertEquals("Default (1)", Preset.copyName("Default", emptyList()))
        assertEquals("Default (2)", Preset.copyName("Default", listOf("Default (1)")))
        assertEquals("Default (3)", Preset.copyName("Default (1)", listOf("Default (1)", "Default (2)")))
    }

    @Test
    fun `a copy of a long name stays within length`() {
        val name = "A".repeat(Preset.MAX_NAME_LENGTH)

        val copy = Preset.copyName(name, emptyList())

        assertEquals(Preset.MAX_NAME_LENGTH, copy.length)
        assertTrue(copy.endsWith(" (1)"))
    }

    @Test
    fun `every part has its default among the app's presets, and their ids are their own`() {
        PresetPart.entries.forEach { part ->
            assertTrue(BuiltInPresets.default(part) in BuiltInPresets.of(part))
            BuiltInPresets.of(part).forEach { assertEquals(it, BuiltInPresets.of(it.id)) }
        }
    }

    @Test
    fun `an author's note preset stays short, as the narrator reads it closest to what it writes`() {
        BuiltInPresets.of(PresetPart.AuthorsNote).forEach { assertTrue(it.text.length <= 300, it.name) }
    }
}
