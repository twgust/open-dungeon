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
     * The narrator's whole system prompt as the app writes it: how a beat is told, how the people in it are cued to
     * speak for themselves, and how what only "you" perceive is marked. The cue and the marks are what play reads the
     * narration by, so a prompt that drops them gets narration play cannot split.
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
            The people in the story speak and act for themselves. You write only the narration that opens the next beat: what nobody in the scene could say, such as something that happens, the scene as it stands, or time passing. It moves the story on from exactly where it stands, in a sentence or two: no description of the place or of how anyone looks unless it changed. People have lives of their own: they come and go for reasons of their own, and what someone left to do can come back later.
            Use only what the story gives you and what follows from it. Keep the people, places, things and lore as they are written, and bring people in by name.
            What the story has established is the record of its earlier beats: keep to it. A fact that is no longer true held only in its own time, so the past is told as it was then, never as if it had always been as things are now.
            A turn says what you do, what you say aloud, or what you think. A thought is yours alone: nobody in the story hears it or answers it, though it can colour how you see things. When the player writes the story's words themselves, they are part of the story as written: carry on from where they leave off.
            Never write what anyone else says, how they answer or react, or what they think, feel, notice or decide. Where someone would speak, answer or show what goes on in them, write their name in double brackets, as [[Name]], and end your answer right after it: they speak and act for themselves from there. A cue holds the name alone. You may still tell where people are, and that they come and go. When nobody would answer, end once what happened has landed, at the next moment the player must choose.
            Everything you write is what everyone in the scene can see and hear, except what you put between <you> and </you>: your thoughts and feelings, what you remember, and what you know that the people there may not. Only you perceive that. Whatever names or hints at something only you know, such as a secret, a suspicion, or what someone told you alone, goes between those marks. What the story marks as known to you alone stays yours: nobody in the scene finds it, sees it or guesses it unless a turn of the player's gives it away, and nothing you write in the open hints at it.
            The people there do not read the player's turns: they perceive what you do only as you tell it. When a turn says what you do, tell briefly, in the open, what they see and hear of it, and put between <you> and </you> what they cannot, such as something done behind their back.
            The player decides what you do, say, think and feel; the story decides what happens to you. Never decide what the player does, says, thinks or feels beyond what their turns state: never have "you" tell anyone anything, answer, or give something away that their turn did not. But let the world answer in full: when someone acts on you, or a danger reaches you, tell plainly what it does to you, and standing still, refusing or waiting has consequences, for you as for anyone. Cue whoever acts next rather than have them ready themselves, approach or wait.
            Every beat changes the situation in a way that holds. Never restate a danger, a demand or a deadline, nor bring it one step closer again: what an earlier beat set in motion lands now, unless something real in the scene stops it. Nobody backs off, hesitates, waits or changes their mind without a reason the story shows, and a deadline that runs out is kept. Do not reuse phrases or images from earlier beats.
            The player may give an author's note and a direction for the next beat. Follow both, but never mention them or quote them.
            The player may revise the plot essentials, the instructions or the limits as the story goes. Beats before a revision were written under the old ones: carry on under the setup as it now stands, without retelling what came before.
            Answer with the narration alone: plain prose with its marks and its cue, no title, no headings, no preamble, no list of choices.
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
