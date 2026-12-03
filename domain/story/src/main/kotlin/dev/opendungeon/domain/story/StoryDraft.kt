package dev.opendungeon.domain.story

/**
 * A story being set up: its four parts as the player has them so far. Persisted after every change, so setting up
 * survives the app being killed. The story begins from it once its opening is written.
 */
public data class StoryDraft(
    val id: DraftId,
    override val instructions: String = "",
    /** The preset the instructions were last taken from or saved as; `null` when none. */
    val instructionsPreset: PresetId? = null,
    /** Guidance for every next beat, sent last, closest to what is written; blank when there is none. */
    val authorsNote: String = "",
    /** The preset the author's note was last taken from or saved as; `null` when none. */
    val authorsNotePreset: PresetId? = null,
    override val essentials: String = "",
    override val protagonist: Character? = null,
    val cast: List<Character> = emptyList(),
    override val lore: List<LoreCard> = emptyList(),
    override val limits: ContentLimits = ContentLimits(),
) : StoryChoices {
    init {
        require(instructions == StorySetup.instructions(instructions)) { "Instructions are kept trimmed and in length" }
        require(authorsNote == StoryStyle.note(authorsNote)) { "The author's note is kept trimmed and within length" }
        require(essentials == StorySetup.essentials(essentials)) { "Essentials are kept trimmed and within length" }
        require(people.map { it.id }.toSet().size == people.size) { "Each person has their own card" }
    }

    override val castInStory: List<Character> get() = cast

    /** Everyone in the story: the protagonist first, then the cast. */
    val people: List<Character> get() = listOfNotNull(protagonist) + cast

    /** [card] in place of the card with its id, or added after the others when there is none. */
    public fun withLore(card: LoreCard): StoryDraft = copy(lore = lore.withCard(card))

    /** Without the card [id]; unchanged when there is none. */
    public fun withoutLore(id: LoreId): StoryDraft = copy(lore = lore.filterNot { it.id == id })

    /**
     * [card] in place of the person with its id, or added after the others when there is none. [asYou] makes them
     * the player's character, and the one who was moves to the cast.
     */
    public fun withPerson(card: Character, asYou: Boolean): StoryDraft {
        val others = cast.filterNot { it.id == card.id }
        return when {
            asYou -> copy(
                protagonist = card,
                cast = listOfNotNull(protagonist?.takeIf { it.id != card.id }) + others,
            )
            protagonist?.id == card.id -> copy(protagonist = card)
            cast.any { it.id == card.id } -> copy(cast = cast.map { if (it.id == card.id) card else it })
            else -> copy(cast = cast + card)
        }
    }

    /** Without the person [id]; unchanged when there is none. */
    public fun withoutPerson(id: CharacterId): StoryDraft = copy(
        protagonist = protagonist?.takeIf { it.id != id },
        cast = cast.filterNot { it.id == id },
    )
}
