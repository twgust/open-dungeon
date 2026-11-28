package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class CharacterTest {

    private val maren = Character(id = CharacterId("m"), name = "Maren Kask")

    @Test
    fun `lines read and write through one door, kept as typed`() {
        val edited = maren.with(CharacterLine.Wants, "Her mother's bones back ")
        assertEquals("Her mother's bones back ", edited[CharacterLine.Wants], "a field mid-word keeps its space")
        assertNull(edited.with(CharacterLine.Wants, " ")[CharacterLine.Wants], "blank clears the line")
    }

    @Test
    fun `personality is a list typed as commas`() {
        val edited = maren.with(CharacterLine.Personality, "stubborn, dry,, secretly loyal")
        assertEquals(listOf("stubborn", "dry", "secretly loyal"), edited.personality)
        assertEquals("stubborn, dry, secretly loyal", edited[CharacterLine.Personality])
    }

    @Test
    fun `age and gender are properties like any other, with labels told apart by case alone`() {
        val aged = maren.with(CharacterLine.Age, "fifty")
        assertEquals(listOf(Property("Age", "fifty")), aged.properties)
        assertEquals("fifty", aged.property(" age")?.value)
        val older = aged.withProperty("AGE", "sixty")
        assertEquals(listOf(Property("Age", "sixty")), older.properties, "kept where it was, under its first label")
        assertNull(older.with(CharacterLine.Age, "")[CharacterLine.Age])
    }

    @Test
    fun `any label fits, for a cat as well as an emperor`() {
        val cat = Character(id = CharacterId("c"), name = "Admiral")
            .withProperty("Species", "a goldfish who talks")
            .withProperty("Age", "three, in fish years")
        assertEquals(listOf("Species", "Age"), cat.properties.map { it.label })
    }

    @Test
    fun `two properties may not share a label`() {
        assertFailsWith<IllegalArgumentException> {
            Character(CharacterId("x"), properties = listOf(Property("Age", "1"), Property("age", "2")))
        }
    }

    @Test
    fun `a line that stands for the first of several sets that one and keeps the rest`() {
        val voiced = maren.copy(voice = Voice(examples = listOf("Saints don't haggle.", "I do.")))
        assertEquals(
            listOf("Count it again.", "I do."),
            voiced.with(CharacterLine.VoiceLine, "Count it again.").voice.examples,
        )
        assertEquals(listOf("I do."), voiced.with(CharacterLine.VoiceLine, null).voice.examples)
    }

    @Test
    fun `the card alone leaves how they start to the ledger`() {
        val full = maren.withProperty("Age", "fifty").copy(secret = Secret.Sealed("She forged it"))
        assertEquals(maren, full.card())
    }
}
