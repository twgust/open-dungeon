package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NameRulesTest {

    private val english = tradition("english")
    private val oldEnglish = tradition("old-english")

    private fun person(name: String, role: String? = null, vararg properties: Property) =
        Character(CharacterId("p"), role = role, name = name, properties = properties.toList())

    private fun judge(name: String, tradition: NameTradition = english, playerWords: List<String> = emptyList()) =
        nameRules.judge(person(name), tradition, playerWords)

    @Test
    fun `common names of the day fit a story set today, with titles, nicknames and initials`() {
        listOf(
            "Gary Johnson",
            "James",
            "Dr. Karen Webb",
            "Robert \"Bobby\" Holt",
            "Mary-Beth O'Brien",
            "Steve J. Miller",
            "Ingrid Lindqvist",
            "Chidi Okafor",
            "Aunt Debbie",
        ).forEach { assertEquals(NameVerdict.Fits, judge(it), it) }
    }

    @Test
    fun `a name nobody carries does not fit a story set today`() {
        assertEquals(NameVerdict.OutOfPlace(listOf("marlow")), judge("Marlow Finch"))
        assertEquals(NameVerdict.OutOfPlace(listOf("rowan", "ashcombe")), judge("Rowan Ashcombe"))
    }

    @Test
    fun `a worn name never fits, whatever the tradition`() {
        assertEquals(NameVerdict.Worn(setOf("kael*", "voss")), judge("Kael Voss"))
        assertEquals(NameVerdict.Worn(setOf("elara")), judge("Elara", tradition("open")))
    }

    @Test
    fun `a name the player wrote is theirs`() {
        assertEquals(NameVerdict.Fits, judge("Marlow", playerWords = listOf("my landlord Marlow")))
        assertEquals(NameVerdict.Fits, judge("Elara", playerWords = listOf("a nurse called Elara")))
    }

    @Test
    fun `a fantasy story keeps to grounded medieval names, epithets and patronyms`() {
        listOf("Osric", "Wat the Cooper", "Hild Underhill", "Godric of Ashdown").forEach {
            assertEquals(NameVerdict.Fits, judge(it, oldEnglish), it)
        }
        assertEquals(NameVerdict.Fits, judge("Ragnar Ulfsson", tradition("old-norse")))
        assertEquals(NameVerdict.Fits, judge("Sigrid Haraldsdottir", tradition("old-norse")))
        assertEquals(NameVerdict.OutOfPlace(listOf("gary")), judge("Gary", oldEnglish))
        assertEquals(NameVerdict.OutOfPlace(listOf("marlow")), judge("Marlow", oldEnglish))
    }

    @Test
    fun `only someone of strange power or no humanity carries a name of their own`() {
        val mage = person("Ysmeraldine", role = "high mage of the tower")
        val farmer = person("Ysmeraldine", role = "turnip farmer")
        val dragon = person("Ysmeraldine", null, Property("Species", "dragon"))

        assertEquals(NameVerdict.Fits, nameRules.judge(mage, oldEnglish))
        assertEquals(NameVerdict.OutOfPlace(listOf("ysmeraldine")), nameRules.judge(farmer, oldEnglish))
        assertEquals(NameVerdict.Fits, nameRules.judge(dragon, oldEnglish))
        assertEquals(NameVerdict.OutOfPlace(listOf("ysmeraldine")), nameRules.judge(mage, english))
    }

    @Test
    fun `a human species is still held to the tradition`() {
        val human = person("Marlow", null, Property("Species", "human"))

        assertEquals(NameVerdict.OutOfPlace(listOf("marlow")), nameRules.judge(human, english))
    }

    @Test
    fun `an open tradition only turns down worn names`() {
        assertEquals(NameVerdict.Fits, judge("Kleon", tradition("open")))
    }

    @Test
    fun `a stand-in keeps the shape of the old name and the person's gender`() {
        val doctor = person("Dr. Marlow Finch the Younger", null, Property("Gender", "man"))
        val her = person("Rowan", null, Property("Gender", "woman"))

        assertEquals(
            "Dr. Gary Johnson the Younger",
            nameRules.standIn(doctor, englishNaming.offered, english, emptyList()),
        )
        assertEquals("Karen", nameRules.standIn(her, englishNaming.offered, english, emptyList()))
    }

    @Test
    fun `a stand-in skips names already taken, and says first a name said first`() {
        val him = person("Marlow Finch", null, Property("Gender", "man"))
        val chinese = Naming(tradition("chinese"), NameSample(listOf("Mei"), listOf("Wei"), listOf("Zhang")))

        assertEquals(
            "James Webb",
            nameRules.standIn(him, englishNaming.offered, english, listOf("Gary Johnson")),
        )
        assertEquals("Zhang Wei", nameRules.standIn(him, chinese.offered, chinese.tradition, emptyList()))
        assertEquals(null, nameRules.standIn(him, NameSample.NONE, english, emptyList()))
    }

    @Test
    fun `every bundled name fits its own tradition, and none is worn`() {
        val worn = BundledWornNames()
        nameTraditions.all.forEach { tradition ->
            (tradition.feminine + tradition.masculine + tradition.family).forEach { name ->
                assertTrue(worn.foundIn(name).isEmpty(), "${tradition.id} offers worn $name")
                assertEquals(NameVerdict.Fits, nameRules.judge(person(name), tradition), "${tradition.id}: $name")
            }
        }
    }
}
