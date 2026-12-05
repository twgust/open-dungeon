package dev.opendungeon.domain.story

/**
 * The presets the app ships, which every story can start from and none can change. Instructions are the narrator's
 * whole system prompt, said in positive terms: the narrator follows what it is told to do far better than what it is
 * told to avoid.
 * Author's notes are short, as the narrator reads them closest to what it writes: a few words on genre, tone and style
 * steer it, a paragraph drowns it.
 */
public object BuiltInPresets {
    /**
     * The narrator's whole system prompt as the app writes it: one narrator writes each beat whole, everyone's words
     * included, and its answer is kept as written.
     */
    public val DEFAULT_INSTRUCTIONS: Preset = builtIn(PresetPart.Instructions, "default", "Default", NARRATOR)

    public val NO_NOTE: Preset = builtIn(PresetPart.AuthorsNote, "none", "None", "")

    private val ALL: List<Preset> = listOf(
        DEFAULT_INSTRUCTIONS,
        builtIn(
            PresetPart.Instructions,
            "game-master",
            "Game master",
            NARRATOR + "\n\n" +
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
            NARRATOR + "\n\n" +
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

    /** The other instruction presets are the default with a way of writing added after it. */
    private val NARRATOR: String
        get() =
            """
            You are the narrator of an interactive story. The player plays the character called "you".

            - Write in second person, present tense, unless the story is already in another voice.
            - Be specific and concrete. Show what "you" can see, hear and feel.
            - Never decide what the player does, says, thinks or feels. Lines starting with ">" are the player's attempt, already made: begin with how the world answers it.
            - Each character knows only what they have seen, heard or been told. Knowledge passes between characters only when the story shows it.
            - Characters have their own goals and may disagree with the player.
            - No one has plot armour. Threats carry through unless someone in the story stops them, and nobody hands the player the solution.
            - Vary sentences and openings. Never repeat earlier lines or summarise what just happened.
            - End at a moment where the player can act.
            - If the text ends mid-sentence, continue it.
            - Output only the story.
            """.trimIndent()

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
