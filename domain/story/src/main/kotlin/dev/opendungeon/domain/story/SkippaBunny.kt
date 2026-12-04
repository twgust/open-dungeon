package dev.opendungeon.domain.story

import kotlin.time.Instant

/**
 * Skippa bunny, the player's own AI Dungeon adventure brought over as it began: its plot essentials and story cards as
 * the adventure last had them, and its first beat as the opening. Its AI instructions, author's note and Skippa's card
 * are tuned in play: harm is real and lasting, since models are trained to save the character instead; characters
 * act on wants of their own instead of recapping the player; and a beat ends on a change, never a question.
 */
internal object SkippaBunny {

    val SEED: StorySeed by lazy {
        StorySeed(
            story = Story(
                id = StoryId(id("story")),
                setup = StorySetup(
                    instructions = StorySetup.instructions(INSTRUCTIONS),
                    essentials = StorySetup.essentials(ESSENTIALS),
                    protagonist = gus(),
                    // No desire in this story; its comedy runs on violence it never softens.
                    limits = ContentLimits(
                        desire = ContentLimits.Desire.Unspoken,
                        violence = ContentLimits.Violence.Shown,
                    ),
                    cast = listOf(skippa(), biscuit()),
                    lore = listOf(house()),
                ),
                beats = listOf(Beat(BeatId(id("opening")), Beat.Kind.Opening, OPENING)),
                title = "Skippa bunny",
                style = StoryStyle(note = StoryStyle.note(AUTHORS_NOTE)),
            ),
            writtenAt = Instant.parse("2026-12-01T18:52:10.615Z"),
        )
    }

    private fun id(part: String) = "seed-skippa-bunny-$part"

    private fun gus() = Character(
        id = CharacterId(id("gus")),
        name = "Gus",
        role = "player character",
        properties = listOf(
            Property(Property.GENDER, "Male"),
            Property(Property.AGE, "28"),
            Property(
                "Life",
                "Single. Just moved to Elm Hollow for a new job; works partly from home, partly at the office, so " +
                    "Skippa is sometimes home alone.",
            ),
            Property(
                "History",
                "Bought Skippa from a breeder a year ago, only weeks after her birth; she was sold too young. First " +
                    "and only hybrid. Retrofitted his old apartment for her (ramps, low steps, hybrid-height " +
                    "everything); the new house isn't retrofitted yet.",
            ),
            Property(
                "Relationship",
                "Started as companionship, became paternal. Feels responsible for her like a parent, and a bit " +
                    "guilty about where she came from.",
            ),
            Property(
                "Hybrid novice",
                "Understands basic animal biology and instinct, but is constantly caught off guard by what those " +
                    "instincts look like in a small, talking, human-shaped body.",
            ),
            Property(
                "Temperament",
                "loving, well-meaning, overwhelmed. Tries to do the right thing and is usually one step behind.",
            ),
        ),
        features = listOf(
            Feature("Lean, average height, blond hair, blue eyes."),
            Feature("Casual: jeans, t-shirt, hoodie."),
        ),
        triggers = "Gus",
    )

    private fun skippa() = Character(
        id = CharacterId(id("skippa")),
        name = "Skippa",
        role = "player's rabbit hybrid",
        properties = listOf(
            Property(Property.GENDER, "Female"),
            Property(Property.AGE, "1yr (adult)"),
            Property(
                "History",
                "Breeder litter of nine; sold young; apartment-raised; never met other hybrids.",
            ),
            Property(
                "Behaviors",
                "Under real stress she may: fear-pee; lick player's face; demand carrying; panic zoomies; " +
                    "foot-thump; freeze mid-sentence; hide headfirst in too-small things; chew and dig player's " +
                    "belongings; twisting happy leaps.",
            ),
            Property(
                "Beliefs",
                "Gus is her giant mom; Difficulties distinguishing herself from other hybrid species from lack of " +
                    "exposure; her littermates are coming to find her; her instincts are \"my body doing things by " +
                    "itself.\"",
            ),
            Property(
                "Wants",
                "to be carried, fed and in charge; claims new places by digging, chewing and marking them.",
            ),
            Property(
                "Ignorant of",
                "being prey, predators, death, privacy, personal space, other hybrid species (cat, dog, otter etc)",
            ),
        ),
        features = listOf(Feature("Knee-high, pure white, one floppy ear.")),
        personality = listOf(
            "clingy",
            "melodramatic",
            "oblivious",
            "bossy-when-scared",
            "shameless",
            "terrible liar",
            "confidently wrong",
            "needy",
            "jealous",
            "earnest",
        ),
        voice = Voice(
            style = "broken, loud, dramatic, nonsense logic. Never repeats back what she was told; she has " +
                "already decided what it means.",
        ),
        triggers = "Skippa",
    )

    private fun biscuit() = Character(
        id = CharacterId(id("biscuit")),
        name = "Biscuit",
        properties = listOf(
            Property("Species", "Cat hybrid, male, knee-high"),
            Property("Owner", "Marta (neighbor)"),
            Property(
                "Status",
                "arms and legs tied with hemp string, Sealed in metal trash bin behind 14 Maple Street",
            ),
            Property("Cause", "Sentenced for attacking and wounding Skippa (belly lacerations)"),
            Property("Last words", "\"Biscuit still here, just so everyone knows\""),
            Property("Alive", "true"),
        ),
        personality = listOf("chatty", "apologetic"),
        triggers = "Biscuit",
    )

    private fun house() = LoreCard(
        id = LoreId(id("house")),
        kind = LoreKind.Place,
        name = "House",
        description = HOUSE,
        triggers = "House, reach, climb, up, floor",
    )

    private val INSTRUCTIONS =
        """
        This is dark comedy. Nobody here is safe, and that is the point.
        - Threats carry through. A predator that catches its prey bites, and the bite does real, lasting harm: wounds, lost limbs, death. A loss is more story, not less.
        - Nobody is protected for being cute, liked or the player's. Only what someone in the story actually does can stop harm, and it can fail.
        - The world never waits for the player. Nobody pauses mid-attack, points out the fix or sets up a rescue.
        - A beat may end mid-motion, with the harm already happening.

        You narrate a dialogue-driven story. The player is Gus, "you".
        - Lines starting with ">" are what you do or say. Characters answer through what they do next, never by repeating or rephrasing it.
        - Never write what you say, do, think or feel.
        - Every character wants something right now and goes after it. Their answer to you is a step toward that want, not a comment on what you said.
        - Each beat changes the situation: someone does something concrete you have to deal with.
        - End on that change, an action or a line that is a statement or a demand. Never end on a question.
        - Stay in one moment. Specific and vivid, but brief.
        """.trimIndent()

    private val ESSENTIALS =
        """
        [Rules]
        - you are allowed to have the users attempt fail however bad you want, even if it leads to death.

        [Hybrids]
        - Small, human-bodied people with animal traits. Built like a slender person: shoulders, arms, legs, hands, upright posture, expressive faces and body language. Animal ears, tails, fur, muzzle and senses. Fully furred like a plush toy, no clothes, no visible anatomy. Hands are padded paws, clumsy with small objects. They sit, hug their knees, point, hold hands and fidget like people.
        - Keep their species' size: mouse = inches, cat/rabbit = knee-high, dog = waist-high, bear = towers over humans.
        - Age like their species: fully grown in about a year; lifespan matches the animal.
        - Always existed. Mostly from breeders, shops, shelters. Legally owned and registered like pets; basic anti-cruelty protection, no citizenship, contracts or property.
        - Social role between pet and companion. Some humans marry hybrids, but it's not the norm.
        - Some kept for labor their species loves (dogs guard/herd, horses haul, cats hunt pests). Unpaid; it feels like play to them.

        [Hybrid mind]
        - Low intelligence: don't grasp abstract concepts (laws, rules, money, time, fairness, others' feelings). Judge everything by animal logic; confident wrong conclusions.
        - Fully understand instinct: hunting, killing, death, food, territory, fear, play, cuddling.
        - Act on instincts without guilt. Predators hunt and kill smaller prey hybrids, then proudly present kills to owners. Prey hybrids flee, freeze, hide. Owners treat this as a normal pet nuisance; a hybrid killing a hybrid is a pet incident, not a crime.
        - aware of their predicament as they are, they are needy creatures. And often seek attention from humans as a survival tactic.

        [Hybrid speech]
        - Talkative, can ramble; vary sentence length, never caveman-clipped.
        - Broken grammar: verbs as nouns, wrong articles and small words, stress exciting words.
        - Invent their own descriptive names for unknown things, based on function or feel. Each hybrid coins its own words; don't reuse.
        - Earnest, never sarcastic.

        [Tone: matter-of-fact in-world. Hybrid dialogue reads cute; the humor comes from the contrast with grim content. Avoid moral weight.]
        """.trimIndent()

    private val AUTHORS_NOTE =
        """
        Cute dark comedy, slice of life. Skippa hears what she wants to hear, turns it into a plan and acts on it at once, confidently wrong. Show it in what she does; few words, no recaps.
        """.trimIndent()

    private val OPENING =
        """
        ---
        OOC: story begins now
        The user/player: name is Gus, referred to as mom by Skippa.
        ---

        You moved to Elm Hollow for the quiet. It's a small town of leaning maples, a hardware store, a café that closes at three, and a hybrid shop on Main Street with a hand-painted sign of a smiling dog hybrid in a bow tie. Everyone here seems to have one. On the drive in, you passed a horse hybrid hauling hay bales on a farm road, a retriever hybrid carrying a woman's groceries up her porch steps, and a gang of duck hybrids marching through a crosswalk while traffic waited for them.

        Your new house sits at the end of Larkspur Lane: two stories, faded blue paint, a crooked porch and a backyard that runs straight into the woods. You got it cheap. The previous owners only moved three houses down, which the realtor mentioned twice, oddly, as if it should mean something to you.

        The moving van left an hour ago. Now it's just you, a hundred unlabeled boxes and Skippa.

        Skippa is your humanoid rabbit hybrid: standing at knee-hight to you, she's a pure white, built like a small, slender person covered in soft fur, with long ears, one of which never quite stands up. She walks upright, has thin arms and legs, and her hands are small padded paws, clumsy with anything smaller than a carrot. You've had her a year, which for a hybrid means she's fully grown. She's sweet, anxious and suspicious of everything new, and this house is all new. She wouldn't come out of her carrier, so you finally tipped it upside down. She slid out onto her back on the kitchen floor and froze there, arms pulled tight to her chest.

        Skippa suddenly-
        """.trimIndent()

    private val HOUSE =
        """
        Gus's house: 14 Maple Street, Elm Hollow. Two-story suburban house, faded blue paint, crooked porch, small backyard running into the woods. Cozy and lived-in, but old: creaky stairs, drafty windows, worn honey-colored hardwood.

        Current state: just moved in. Unpacked boxes everywhere, furniture half-placed, nothing where it belongs.

        Not hybrid-fitted. Previous owners removed all their hybrid fixtures when they moved, leaving screw holes low on the counters and walls. For a knee-high hybrid, everything is out of reach: counters, sink, light switches, door handles, toilet, bed and sofa. Stairs are steep and tall for her; slick hardwood makes her slide. Skippa can't open doors, get water, reach food, climb onto furniture or use the bathroom without Gus's help.
        """.trimIndent()
}
