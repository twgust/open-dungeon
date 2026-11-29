package dev.opendungeon.domain.story

/**
 * How one version of a beat was told, part by part, with who could perceive each part and whose words it is.
 *
 * It is recorded by whatever wrote the version, which knows this for certain: the narration pipeline knows who it
 * gave each line to, and the player knows whom they whispered to. Nothing has to guess it from the prose afterwards,
 * which models do badly. Read in order, the parts make the version's [text].
 */
public data class Telling(val parts: List<Told>) {
    init {
        require(parts.isNotEmpty()) { "A telling tells something" }
    }

    /** The version as the player reads it: each part after a space, or after a blank line when it opens a paragraph. */
    val text: String
        get() = buildString {
            parts.forEachIndexed { index, part ->
                if (index > 0) append(if (part.opensParagraph) PARAGRAPH else SPACE)
                append(part.text)
            }
        }

    /** Everyone who speaks or acts in a part of their own, in the order they first do. */
    val speakers: List<Speaker> get() = parts.mapNotNull(Told::speaker).distinct()

    public companion object {
        private const val PARAGRAPH = "\n\n"
        private const val SPACE = " "
    }
}

/**
 * One part of a [Telling]: prose, or what one person says and does.
 *
 * @property heardBy who besides the player's character perceived it.
 * @property speaker whose words and actions it is; `null` for the narration, or the player's own turn.
 * @property opensParagraph whether it starts a paragraph of its own rather than running on from the part before.
 */
public data class Told(
    val text: String,
    val heardBy: Hearers = Hearers.Present,
    val speaker: Speaker? = null,
    val opensParagraph: Boolean = false,
) {
    init {
        require(text.isNotBlank()) { "A part says something" }
        require(text == text.trim()) { "Parts are joined by the telling, so none starts or ends with a space" }
    }
}

/** Who besides the player's character perceived a part of a beat. The player's character perceives every part. */
public sealed interface Hearers {
    /** Everyone in the scene: what is said and done in the open. */
    public data object Present : Hearers

    /**
     * Only [people]: a whisper, or something only some of those present could see. When [people] is empty, the
     * player's character alone: a thought, a feeling, a memory, or what they know and nobody else there does.
     */
    public data class Only(val people: Set<CharacterId>) : Hearers

    public companion object {
        /** The player's character alone. */
        public val You: Hearers = Only(emptySet())
    }
}

/** Who a part of a beat belongs to: someone with a card or met in play, or someone the beat only named. */
public sealed interface Speaker {
    public data class Person(val id: CharacterId) : Speaker

    /** Someone with no card and never met before, such as "the innkeeper", by the name the beat gave them. */
    public data class Unnamed(val name: String) : Speaker {
        init {
            require(name.isNotBlank()) { "Someone who speaks is called something" }
        }
    }
}
