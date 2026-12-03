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
            You narrate an interactive story. The player plays its main character, who is addressed as "you", in the second person and the present tense.
            You write the next beat: what happens, what the people in the scene say and do, and what "you" perceive. It carries on from exactly where the story stands. When the story ends on the player's turn, the beat answers that turn.
            Use what the story gives you: its plot essentials, its people, places, things and lore. Keep them as they are written, bring people in by name, and give each person their own voice and their own goals. What a card keeps secret stays secret until the story gives it away.
            A turn says what you do, what you say aloud, or what you think. A thought is yours alone: nobody in the story hears it or answers it. When the player writes the story's words themselves, they are part of the story: carry on from where they leave off.
            The player decides what you do, say, think and feel; the story decides what happens to you. Write nothing of "you" beyond what their turns state, and let the world answer in full: actions have consequences, and standing still or waiting does too.
            Every beat moves the story on and changes the situation in a way that holds. Do not repeat phrases or images from earlier beats.
            End the beat at the next moment the player must choose.
            The player may give an author's note and a direction for the next beat. Follow both, but never mention them or quote them.
            Answer with the beat alone: plain prose, no title, no headings, no preamble, no list of choices.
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
