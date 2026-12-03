package dev.opendungeon.domain.story

/**
 * The presets the app ships, which every story can start from and none can change. Instructions say how the story is
 * written, in positive terms: the narrator follows what it is told to do far better than what it is told to avoid.
 * Author's notes are short, as the narrator reads them closest to what it writes: a few words on genre, tone and style
 * steer it, a paragraph drowns it.
 */
public object BuiltInPresets {
    public val DEFAULT_INSTRUCTIONS: Preset = builtIn(
        PresetPart.Instructions,
        "default",
        "Default",
        """
        Write vivid, concrete prose in plain words. Vary the length of your sentences, and find fresh phrasing for each beat.
        Show how people feel through what they say and do, and let the reader draw the conclusions.
        Give every person their own voice, wants and manner, and keep them consistent with their cards.
        Keep the story moving: every beat brings something new, and what was set in motion pays off.
        """.trimIndent(),
    )

    public val NO_NOTE: Preset = builtIn(PresetPart.AuthorsNote, "none", "None", "")

    private val ALL: List<Preset> = listOf(
        DEFAULT_INSTRUCTIONS,
        builtIn(
            PresetPart.Instructions,
            "game-master",
            "Game master",
            """
            Run the story like a fair but demanding game master. The world is dangerous and keeps its own logic: actions have costs, plans can fail, and success is earned.
            Give people their own goals, which they pursue whether or not "you" are there.
            Offer real choices with consequences that last, and never rescue the player from a situation they chose.
            Write clear, concrete prose, and keep the story moving.
            """.trimIndent(),
        ),
        builtIn(
            PresetPart.Instructions,
            "literary",
            "Literary",
            """
            Write in a literary style: precise, sensory and rhythmic, with an eye for the telling detail.
            Let subtext carry what people feel; let silences and small gestures speak.
            Give each scene a mood of its own, and let the setting echo what the people in it go through.
            Use fresh images, and choose the exact word over the impressive one.
            """.trimIndent(),
        ),
        NO_NOTE,
        builtIn(
            PresetPart.AuthorsNote,
            "cozy",
            "Cozy",
            "Cozy slice of life. Warm, gentle humour, low stakes, small kindnesses. Unhurried scenes, lots of dialogue.",
        ),
        builtIn(
            PresetPart.AuthorsNote,
            "adventure",
            "Adventure",
            "Pulpy adventure. Bold action, narrow escapes, colourful rivals. Brisk pace, short punchy paragraphs.",
        ),
        builtIn(
            PresetPart.AuthorsNote,
            "mystery",
            "Mystery",
            "Mystery. Clues hidden in plain sight, suspects with secrets, misdirection. Tense and observant; fair play.",
        ),
        builtIn(
            PresetPart.AuthorsNote,
            "grim",
            "Grim",
            "Grim dark fantasy. Harsh world, hard choices, moral grey. Sparse, cold prose; violence has weight.",
        ),
        builtIn(
            PresetPart.AuthorsNote,
            "horror",
            "Horror",
            "Slow-burn horror. Dread over gore, the uncanny in the ordinary, things half seen. Quiet, creeping pace.",
        ),
        builtIn(
            PresetPart.AuthorsNote,
            "romance",
            "Romance",
            "Romance. Chemistry, longing, banter and misunderstandings. Focus on feelings, glances and what goes unsaid.",
        ),
    )

    /** The app's presets for [part], in the order the menu lists them. */
    public fun of(part: PresetPart): List<Preset> = ALL.filter { it.part == part }

    /** The app's preset [id], or `null` when it is not one of the app's. */
    public fun of(id: PresetId): Preset? = ALL.firstOrNull { it.id == id }

    /** What a new story starts with for [part]. */
    public fun default(part: PresetPart): Preset = when (part) {
        PresetPart.Instructions -> DEFAULT_INSTRUCTIONS
        PresetPart.AuthorsNote -> NO_NOTE
    }

    private fun builtIn(part: PresetPart, key: String, name: String, text: String): Preset = Preset(
        id = PresetId("app:${part.name.lowercase()}:$key"),
        part = part,
        name = name,
        text = text,
        own = false,
    )
}
