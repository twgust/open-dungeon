package dev.opendungeon.domain.continuity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What a model answers after reading one beat: when and where it happens, what it made true, and who learned
 * what. People are named by the handles the prompt gives them ("you", "c1"), facts by theirs ("f3").
 *
 * Every field is required, so the schema stays valid for strict structured outputs; "none" is an empty list,
 * an empty string or false.
 */
@Serializable
@SerialName("BeatReading")
internal data class BeatReading(
    val time: String,
    val newcomers: List<NewcomerReading>,
    val present: List<String>,
    val record: List<RecordReading>,
    val tell: List<TellReading>,
) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "BeatReading.time" to
                "When this beat happens, as the story puts it; the last scene's time if it gives none",
            "BeatReading.newcomers" to
                "People who matter to the story and come into it this beat without being in the cast yet",
            "BeatReading.present" to "Handles of the cast in the scene this beat, besides you, newcomers included",
            "BeatReading.record" to "New facts this beat establishes",
            "BeatReading.tell" to "Facts already in the ledger that someone learns this beat",
            "Record.key" to "A short handle for this new fact, unique in this answer, such as n1",
            "Record.text" to
                "The fact as one plain, self-contained claim using names, never handles such as c1; for a " +
                "property, only its new value",
            "Record.about" to "Handles of the people it is about, \"you\" included; empty for a fact about no one",
            "Record.involved" to
                "Handles of the people who did it, said it, planned it, decided it or went through it knowingly, " +
                "\"you\" included, wherever they were; each of them knows it",
            "Record.property" to
                "For something true of someone that can change, a short label such as Age, Body, Where or Has; " +
                "the same label the ledger uses for the same thing. Empty for anything else",
            "Record.public" to
                "True for what everyone in the setting knows, whether or not they were there: something done before " +
                "a crowd, news that spreads, a fact of the setting",
            "Record.visible" to "True when anyone who sees the people it is about can tell, such as a new scar",
            "Record.knownBy" to "Handles of the cast who surely perceived it as it happened, besides you",
            "Record.unsureOf" to "Handles of the cast who may have perceived it, when the story leaves it unclear",
            "Record.concerns" to
                "Handles of the places, things and lore it is about, such as l1; empty when it is about none of them",
            "Record.replaces" to
                "The handle of the ledger fact this one makes no longer true, such as f4; empty for most",
            "Newcomer.handle" to "A handle for them in this answer, such as new1, used wherever this answer names them",
            "Newcomer.name" to "Their name as the story gives it; empty while it gives none",
            "Newcomer.role" to
                "Who they are to the story in a few words, such as \"the baker's son\"; empty if unclear",
            "Tell.fact" to "The handle of a ledger fact",
            "Tell.to" to "Handles of the cast who learn it this beat",
            "Tell.by" to "The handle of who told them, \"you\" included; empty when nobody told them",
            "Tell.unsure" to "True when the story leaves it unclear whether they really learned it",
        )

        val EXAMPLE = BeatReading(
            time = "Sunday noon",
            newcomers = listOf(NewcomerReading(handle = "new1", name = "Lina", role = "Helga's niece")),
            present = listOf("c2", "new1"),
            record = listOf(
                RecordReading(
                    key = "n1",
                    text = "short and dyed blue",
                    about = listOf("you"),
                    involved = listOf("you"),
                    property = "Hair",
                    public = false,
                    visible = true,
                    knownBy = listOf("c2"),
                    unsureOf = emptyList(),
                    concerns = emptyList(),
                    replaces = "f2",
                ),
                RecordReading(
                    key = "n2",
                    text = "Saga promised to keep your secret from Helga until the Midsummer fair",
                    about = listOf("c2"),
                    involved = listOf("c2", "you"),
                    property = "",
                    public = false,
                    visible = false,
                    knownBy = listOf("c2"),
                    unsureOf = listOf("c3"),
                    concerns = listOf("l1"),
                    replaces = "",
                ),
            ),
            tell = listOf(TellReading(fact = "f5", to = listOf("c2"), by = "you", unsure = false)),
        )
    }
}

@Serializable
@SerialName("Record")
internal data class RecordReading(
    val key: String,
    val text: String,
    val about: List<String>,
    val involved: List<String>,
    val property: String,
    val public: Boolean,
    val visible: Boolean,
    val knownBy: List<String>,
    val unsureOf: List<String>,
    val concerns: List<String>,
    val replaces: String,
)

@Serializable
@SerialName("Newcomer")
internal data class NewcomerReading(val handle: String, val name: String, val role: String)

@Serializable
@SerialName("Tell")
internal data class TellReading(val fact: String, val to: List<String>, val by: String, val unsure: Boolean)
