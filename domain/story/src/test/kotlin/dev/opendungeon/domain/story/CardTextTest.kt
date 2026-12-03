package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CardTextTest {

    private val id = CharacterId("rin")

    @Test
    fun `a blank template is no card`() {
        CardTemplate.ALL.forEach { template ->
            val kind = template.kind.lore
            if (kind == null) {
                assertNull(CardText.person(id, template.text), "${template.kind}")
            } else {
                assertNull(CardText.lore(LoreId("l"), kind, template.text), "${template.kind}")
            }
        }
    }

    @Test
    fun `a person's lines fill their card, and labels it does not know become properties`() {
        val card = CardText.person(
            id,
            """
            Name: Rin Kurosawa
            Role: Pip's roommate
            Age: sixteen
            Species: black cat
            Looks: sleek black fur
            Looks: a key on a cord
            Personality: unbothered, sly
            Speech: dry, short
            Says: Unpacking is a promise. / Rooms don't get those.
            Wants: 
            Secret: she was expelled once
            Keeps the roof key: always
            Rumoured to be trouble.
            """.trimIndent(),
        )

        assertEquals(
            Character(
                id = id,
                role = "Pip's roommate",
                name = "Rin Kurosawa",
                properties = listOf(
                    Property("Age", "sixteen"),
                    Property("Species", "black cat"),
                    Property("Keeps the roof key", "always"),
                    Property(CardText.ABOUT, "Rumoured to be trouble."),
                ),
                personality = listOf("unbothered", "sly"),
                voice = Voice(
                    style = "dry, short",
                    examples = listOf("Unpacking is a promise.", "Rooms don't get those."),
                ),
                features = listOf(Feature("sleek black fur"), Feature("a key on a cord")),
                secret = Secret.Known("she was expelled once"),
            ),
            card,
        )
    }

    @Test
    fun `a person's card reads back as the text it was written from`() {
        val text =
            """
            Name: Rin Kurosawa
            Role: Pip's roommate
            Age: sixteen
            Looks: sleek black fur
            Personality: unbothered, sly
            Speech: dry
            Wants: the roof to herself
            Secret: she was expelled once
            """.trimIndent()

        assertEquals(text, CardText.of(CardText.person(id, text)!!))
    }

    @Test
    fun `a lore card is its name and the lines after it that say something`() {
        val card = CardText.lore(
            LoreId("l"),
            LoreKind.Place,
            "Name: Juniper Hall\nWhat it is: a boarding school for hybrids\nLooks and sounds: \n\nIt always rains on Sundays.",
        )

        assertEquals(
            LoreCard(
                LoreId("l"),
                LoreKind.Place,
                "Juniper Hall",
                "What it is: a boarding school for hybrids\nIt always rains on Sundays.",
            ),
            card,
        )
        assertEquals(
            "Name: Juniper Hall\nWhat it is: a boarding school for hybrids\nIt always rains on Sundays.",
            CardText.of(card!!),
        )
    }

    @Test
    fun `a lore card needs a name`() {
        assertNull(CardText.lore(LoreId("l"), LoreKind.Thing, "What it is: a key"))
    }

    @Test
    fun `prose with a colon in it stays prose`() {
        val card = CardText.lore(
            LoreId("l"),
            LoreKind.Lore,
            "Name: The tide\nThe rule is simple: nobody swims after dark, ever, whatever they are told.",
        )

        assertEquals("The rule is simple: nobody swims after dark, ever, whatever they are told.", card?.description)
    }
}
