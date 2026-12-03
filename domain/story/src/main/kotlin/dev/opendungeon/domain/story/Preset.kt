package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import kotlinx.coroutines.flow.Flow

@JvmInline
public value class PresetId(public val value: String)

/** The parts of a story that come from presets: words the player picks once and reuses across stories. */
public enum class PresetPart {
    /** How the story is to be written. */
    Instructions,

    /** Guidance for every next beat. */
    AuthorsNote,
}

/**
 * Words for one [part] the player can pick for any story. A preset the app ships is never changed: saving it edited
 * makes the player's own copy, and only the player's own can be renamed or deleted.
 */
public data class Preset(
    val id: PresetId,
    val part: PresetPart,
    val name: String,
    val text: String,
    val own: Boolean,
) {
    init {
        require(name == name(name) && name.isNotEmpty()) { "A preset has a trimmed name within length" }
    }

    public companion object {
        /** Longest name: one line in the preset menu. */
        public const val MAX_NAME_LENGTH: Int = 40

        /** [text] as a name: trimmed and cut to length. */
        public fun name(text: String): String = text.trim().take(MAX_NAME_LENGTH).trimEnd()

        /**
         * The name for a copy of [name] that none of [taken] has: "Default (1)", then "Default (2)". A name that is
         * already a copy counts on from its base, so a copy of "Default (1)" is "Default (2)".
         */
        public fun copyName(name: String, taken: Collection<String>): String {
            val base = COPY.matchEntire(name)?.groupValues?.get(1) ?: name
            val used = taken.toSet()
            return generateSequence(1) { it + 1 }.map { number ->
                val suffix = " ($number)"
                base.take(MAX_NAME_LENGTH - suffix.length).trimEnd() + suffix
            }.first { it !in used }
        }

        private val COPY = Regex("""^(.*\S)\s+\((\d+)\)$""")
    }
}

/**
 * The player's own presets. The app's own come from [BuiltInPresets] and are never stored.
 *
 * Storage failures are expected, if rare, and come back as [StorageError]; nothing here throws them.
 */
public interface PresetRepository {
    /** The player's own presets for [part], oldest first, as they change. */
    public fun own(part: PresetPart): Flow<List<Preset>>

    /** Writes [preset], which must be the player's own, in place of any with its id. */
    public suspend fun save(preset: Preset): Outcome<Unit, StorageError>

    public suspend fun delete(id: PresetId): Outcome<Unit, StorageError>
}
