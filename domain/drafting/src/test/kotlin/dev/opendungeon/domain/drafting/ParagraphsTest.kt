package dev.opendungeon.domain.drafting

import kotlin.test.Test
import kotlin.test.assertEquals

class ParagraphsTest {

    @Test
    fun `every line said and every action stands in a paragraph of its own`() {
        val written = "The landlord taps the counter. “Priya,” he says, tapping the folder. " +
            "“Just the tenant I was hoping to see.” He licks his finger. “Now, I’m not a vampire.”"

        assertEquals(
            listOf(
                "The landlord taps the counter.",
                "“Priya,” he says, tapping the folder.",
                "“Just the tenant I was hoping to see.”",
                "He licks his finger.",
                "“Now, I’m not a vampire.”",
            ).joinToString("\n\n"),
            Paragraphs.of(written),
        )
    }

    @Test
    fun `actions and back to back lines are split, and paragraphs already there are kept`() {
        val written = "*Helga sets down the can.* \"Morning.\" *She squints.* \"Well?\" \"Speak up.\"" +
            "\n\nThe gate creaks."

        assertEquals(
            listOf("*Helga sets down the can.*", "\"Morning.\"", "*She squints.*", "\"Well?\"", "\"Speak up.\"")
                .plus("The gate creaks.")
                .joinToString("\n\n"),
            Paragraphs.of(written),
        )
    }

    @Test
    fun `a line keeps its tag, whatever it ends on`() {
        listOf("\"Fine,\" she says.", "\"Hiya!\" Pip says.", "“Really?” Priya asks.").forEach {
            assertEquals(it, Paragraphs.of(it))
        }
    }

    @Test
    fun `leading whitespace is kept, so a continuation still joins as it should`() {
        assertEquals("\n\nRain.\n\n“In.”", Paragraphs.of("\n\nRain. “In.”"))
    }
}
