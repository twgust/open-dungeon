package dev.opendungeon.data.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/*
 * The backup file's shapes, apart from the domain's and from the database's, so either can change without breaking
 * a backup the player keeps. Every name below stays as written; a new field gets a default, so an older backup still
 * reads. Enum values are written as the fixed names in ArchiveNames.
 */

@Serializable
internal data class ArchiveBody(
    /** Always [FORMAT]: what tells this app's backup from any other JSON. */
    val format: String,
    val version: Int,
    val madeAt: Long,
    val stories: List<JsonElement>,
) {
    companion object {
        const val FORMAT = "open-dungeon-backup"

        /**
         * The version this app writes. A backup with a higher one is from a newer app, and is not read. Version 2
         * sets a story up from AI instructions and plot essentials; a version 1 story's wizard choices are read into
         * its essentials.
         */
        const val VERSION = 2
    }
}

/** One story on its own, with the version of the format it was written in. */
@Serializable
internal data class StoryRecord(val version: Int, val story: StoryBody)

@Serializable
internal data class StoryBody(
    val id: String,
    val title: String? = null,
    val model: String? = null,
    val playedAt: Long,
    val setup: SetupBody,
    val beats: List<BeatBody>,
    val guide: String? = null,
    val unsent: UnsentBody = UnsentBody(),
    val style: StyleBody = StyleBody(),
    /** USD as a plain decimal. */
    val spent: String = "0",
    val revisedAfter: String? = null,
    /** The story's chronicle, its passages in story order; empty in an archive from before. */
    val chronicle: List<PassageBody> = emptyList(),
)

/** A passage of a story's chronicle: its lines, the ids of the beats it tells, and what they read when written. */
@Serializable
internal data class PassageBody(
    val id: String,
    val lines: List<String> = emptyList(),
    val beats: List<String>,
    val fingerprint: String,
    val arc: Boolean = false,
    val kept: Boolean = false,
)

@Serializable
internal data class SetupBody(
    val instructions: String = "",
    /** `null` in a version 1 story, whose wizard choices below are its essentials. */
    val essentials: String? = null,
    val protagonist: PersonBody? = null,
    val limits: LimitsBody = LimitsBody(),
    val cast: List<PersonBody> = emptyList(),
    val lore: List<LoreBody> = emptyList(),
    // A version 1 story's wizard choices: read, never written.
    val genres: List<PhraseBody> = emptyList(),
    val twist: PhraseBody? = null,
    val tone: PhraseBody? = null,
    val setting: PhraseBody? = null,
    val premise: PhraseBody? = null,
)

/** A version 1 wizard choice. */
@Serializable
internal data class PhraseBody(val text: String, val own: Boolean = false)

@Serializable
internal data class LimitsBody(
    val desire: String = ArchiveNames.DEFAULT_DESIRE,
    val violence: String = ArchiveNames.DEFAULT_VIOLENCE,
    val note: String? = null,
)

@Serializable
internal data class PersonBody(
    val id: String,
    val role: String? = null,
    val name: String? = null,
    val properties: List<PropertyBody> = emptyList(),
    val personality: List<String> = emptyList(),
    val wants: String? = null,
    val flaw: String? = null,
    val goodAt: String? = null,
    val voice: VoiceBody = VoiceBody(),
    val habits: List<HabitBody> = emptyList(),
    val features: List<FeatureBody> = emptyList(),
    val secret: SecretBody? = null,
    val triggers: String? = null,
)

@Serializable
internal data class PropertyBody(val label: String, val value: String)

@Serializable
internal data class VoiceBody(
    val style: String? = null,
    val examples: List<String> = emptyList(),
    val tics: List<String> = emptyList(),
    val neverSays: List<String> = emptyList(),
)

@Serializable
internal data class HabitBody(val behaviour: String, val trigger: String? = null)

@Serializable
internal data class FeatureBody(val text: String, val pinned: Boolean = false)

/** [sealed] for a secret only the story reads. */
@Serializable
internal data class SecretBody(val text: String, val sealed: Boolean)

@Serializable
internal data class LoreBody(
    val id: String,
    val kind: String,
    val name: String,
    val description: String? = null,
    val triggers: String? = null,
)

@Serializable
internal data class BeatBody(
    val id: String,
    val kind: String,
    val text: String,
    val mode: String? = null,
    val takes: List<String> = emptyList(),
    val cost: String? = null,
    val tellings: List<TellingBody> = emptyList(),
    /** What the beat is in a story told by its cast; `null` for any other beat, and in an archive from before. */
    val cue: CueBody? = null,
    /** The player's direction the beat was written under; `null` for none, and in an archive from before. */
    val guide: String? = null,
)

/** A beat's cue: whose move ([by], with [person] for a cast member), what kind, who was there, and the dice. */
@Serializable
internal data class CueBody(
    val by: String,
    val person: String? = null,
    val act: String,
    val scene: List<String> = emptyList(),
    val rolls: List<RollBody> = emptyList(),
)

/** How one attempt went; [by] is `null` for something breaking in from outside. */
@Serializable
internal data class RollBody(val by: String? = null, val person: String? = null, val result: String)

/** How one version of a beat was told, part by part. */
@Serializable
internal data class TellingBody(val parts: List<ToldBody>)

/**
 * One part of a telling: [heardBy] `null` for everyone in the scene, else who alone perceived it, empty for the
 * player's character alone; [speaker] a person's id, [unnamed] the name of someone without one.
 */
@Serializable
internal data class ToldBody(
    val text: String,
    val heardBy: List<String>? = null,
    val speaker: String? = null,
    val unnamed: String? = null,
    val paragraph: Boolean = false,
)

@Serializable
internal data class UnsentBody(
    val turn: String = "",
    val mode: String? = null,
    val composer: ComposerBody? = null,
    /** Who of the cast the player put in the scene for the next turn; `null` to carry on as the beats left it. */
    val scene: List<String>? = null,
)

@Serializable
internal data class ComposerBody(val kind: String, val text: String, val beat: String? = null)

@Serializable
internal data class StyleBody(
    val length: String? = null,
    val note: String? = null,
    /** `null` in a story from before stories chose how much their narrator is sent: it is sent the default. */
    val context: Int? = null,
    /** `null` in a story its narrator writes, and in one from before the cast could tell a story. */
    val staging: String? = null,
)
