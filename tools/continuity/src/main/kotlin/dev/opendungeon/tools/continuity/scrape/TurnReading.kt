package dev.opendungeon.tools.continuity.scrape

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the scraper answers after reading one turn: who perceived what, and what the turn changed in the
 * ledger. It is a batch of ledger operations, the same thing a tool-calling scraper would send as calls.
 * Every field is required, so the schema stays valid for strict structured outputs; "none" is an empty list
 * or an empty string.
 */
@Serializable
@SerialName("TurnReading")
internal data class TurnReading(
    val time: String,
    val present: List<String>,
    val thoughts: List<String>,
    val asides: List<AsideReading>,
    val record: List<RecordReading>,
    val tell: List<TellReading>,
) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "TurnReading.time" to "When this turn happens, as the story puts it; the last turn's time if it gives none",
            "TurnReading.present" to "Ids of the cast in the scene this turn, besides the player's character",
            "TurnReading.thoughts" to "Parts of the player's line that are private thoughts, each copied exactly",
            "TurnReading.asides" to "Parts of the story not everyone present perceived, by sentence number",
            "TurnReading.record" to "New facts this turn establishes",
            "TurnReading.tell" to "Facts already known to someone that others learn this turn",
            "Aside.sentences" to "The numbers of the story's sentences that make it up",
            "Aside.perceivedBy" to "Ids of the cast who perceived it, besides the player's character; may be empty",
            "Record.key" to "A short handle for this new fact, unique in this answer, such as n1",
            "Record.text" to
                "The fact as one plain, self-contained claim, using names, and you for the player's character",
            "Record.public" to "True only for what everyone in the setting knows, whether or not they were there",
            "Record.knownBy" to "Ids of the cast who learned it as it happened, besides the player's character",
            "Record.replaces" to
                "The id of the ledger fact this one makes no longer true, such as f4; empty for most facts",
            "Tell.fact" to "The id of a ledger fact, or the key of a fact recorded in this answer",
            "Tell.to" to "Ids of the cast who learn it this turn",
        )

        val EXAMPLE = TurnReading(
            time = "Friday evening",
            present = listOf("mara"),
            thoughts = listOf("*She can't know about the key.*"),
            asides = listOf(AsideReading(sentences = listOf(3, 4), perceivedBy = emptyList())),
            record = listOf(
                RecordReading(
                    key = "n1",
                    text = "Mara has the brass key; you gave it to her at the harbour.",
                    public = false,
                    knownBy = listOf("mara"),
                    replaces = "f4",
                ),
            ),
            tell = listOf(TellReading(fact = "f2", to = listOf("mara"))),
        )
    }
}

@Serializable
@SerialName("Aside")
internal data class AsideReading(val sentences: List<Int>, val perceivedBy: List<String>)

@Serializable
@SerialName("Record")
internal data class RecordReading(
    val key: String,
    val text: String,
    val public: Boolean,
    val knownBy: List<String>,
    val replaces: String,
)

@Serializable
@SerialName("Tell")
internal data class TellReading(val fact: String, val to: List<String>)
