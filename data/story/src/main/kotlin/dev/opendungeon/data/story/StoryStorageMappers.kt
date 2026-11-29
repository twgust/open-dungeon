package dev.opendungeon.data.story

import dev.opendungeon.core.database.play.BeatEntity
import dev.opendungeon.core.database.play.StoredStory
import dev.opendungeon.core.database.play.StoryCharacterEntity
import dev.opendungeon.core.database.play.StoryEntity
import dev.opendungeon.core.database.play.StoryListing
import dev.opendungeon.core.database.play.StoryLoreEntity
import dev.opendungeon.core.database.play.StoryProgress
import dev.opendungeon.core.database.play.TellingColumns
import dev.opendungeon.core.database.play.ToldColumns
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.StorySummary
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.domain.story.Unsent
import dev.opendungeon.domain.story.Voice
import java.math.BigDecimal
import kotlin.time.Instant

/*
 * As for drafts, enum values are written as fixed storage names, and an unknown name falls back to the
 * safest reading instead of failing the whole story.
 */

internal fun Story.toStored(updatedAt: Long): StoredStory = StoredStory(
    story = toEntity(updatedAt),
    characters = listOfNotNull(setup.protagonist?.toEntity(id, StorySlot.PROTAGONIST, position = 0)) +
        setup.cast.mapIndexed { index, person -> person.toEntity(id, StorySlot.CAST, position = index) },
    beats = beatEntities(),
    lore = setup.lore.mapIndexed { index, card -> card.toEntity(id, position = index) },
)

internal fun LoreCard.toEntity(story: StoryId, position: Int) = StoryLoreEntity(
    id = id.value,
    storyId = story.value,
    position = position,
    kind = kind.storageName,
    name = name,
    description = description,
)

/** A card whose name was blanked outside the app cannot be built, so it is left out rather than fail the story. */
private fun StoryLoreEntity.toCard(): LoreCard? = name.takeIf(String::isNotBlank)?.let {
    LoreCard(
        id = LoreId(id),
        kind = LoreKind.entries.firstOrNull { kind -> kind.storageName == this.kind } ?: LoreKind.Lore,
        name = it,
        description = description?.takeIf(String::isNotBlank),
    )
}

private val LoreKind.storageName: String
    get() = when (this) {
        LoreKind.Place -> "place"
        LoreKind.Thing -> "thing"
        LoreKind.Group -> "group"
        LoreKind.Lore -> "lore"
    }

internal fun Story.toEntity(updatedAt: Long): StoryEntity {
    val progress = toProgress(updatedAt)
    return StoryEntity(
        id = id.value,
        title = title,
        genres = setup.genres.map { it.toColumns() },
        twist = setup.twist?.toColumns(),
        tone = setup.tone?.toColumns(),
        setting = setup.setting?.toColumns(),
        premise = setup.premise?.toColumns(),
        limitDesire = setup.limits.desire.storageName,
        limitViolence = setup.limits.violence.storageName,
        limitNote = setup.limits.note,
        guide = progress.guide,
        modelId = model?.value,
        unsentTurn = progress.unsentTurn,
        unsentMode = progress.unsentMode,
        unsentTo = progress.unsentTo,
        styleLength = progress.styleLength,
        styleDialogue = progress.styleDialogue,
        stylePace = progress.stylePace,
        authorNote = progress.authorNote,
        spent = progress.spent,
        revisedAfter = progress.revisedAfter,
        composerKind = progress.composerKind,
        composerText = progress.composerText,
        composerBeatId = progress.composerBeatId,
        updatedAt = updatedAt,
    )
}

/** What a save writes of the story's row: see [StoryProgress]. */
internal fun Story.toProgress(updatedAt: Long): StoryProgress {
    val composer = unsent.composer
    return StoryProgress(
        id = id.value,
        premiseText = setup.premise?.text,
        premiseOwn = setup.premise?.let { it is Phrase.Own },
        toneText = setup.tone?.text,
        toneOwn = setup.tone?.let { it is Phrase.Own },
        settingText = setup.setting?.text,
        settingOwn = setup.setting?.let { it is Phrase.Own },
        limitDesire = setup.limits.desire.storageName,
        limitViolence = setup.limits.violence.storageName,
        limitNote = setup.limits.note,
        revisedAfter = revisedAfter?.value,
        guide = guide,
        unsentTurn = unsent.turn,
        unsentMode = unsent.mode.storageName,
        unsentTo = unsent.to.takeIf { it.isNotEmpty() }?.joinToString("\n") { it.value },
        styleLength = LENGTHS.getValue(style.length),
        styleDialogue = DIALOGUES.getValue(style.dialogue),
        stylePace = PACES.getValue(style.pace),
        authorNote = style.note,
        spent = spent.takeIf { it.signum() > 0 }?.toPlainString(),
        composerKind = composer?.storageName,
        composerText = composer?.text,
        composerBeatId = (composer as? Composer.Edit)?.beat?.value,
        updatedAt = updatedAt,
    )
}

/** A blank stored title reads as none, so the library never shows an empty line for a name. */
internal fun StoryListing.toSummary() = StorySummary(
    id = StoryId(id),
    title = title?.takeIf(String::isNotBlank),
    genres = genres.map { it.toPhrase() },
    playedAt = Instant.fromEpochMilliseconds(updatedAt),
)

internal fun Story.beatEntities(): List<BeatEntity> = beats.mapIndexed { index, beat ->
    BeatEntity(
        id = beat.id.value,
        storyId = id.value,
        position = index,
        kind = beat.kind.storageName,
        text = beat.text,
        mode = beat.mode.takeIf { beat.kind == Beat.Kind.Turn }?.storageName,
        takes = beat.takes.ifEmpty { null },
        cost = beat.cost?.toPlainString(),
        tellings = beat.tellings.map { it.columns() }.ifEmpty { null },
    )
}

private fun Telling.columns() = TellingColumns(
    parts.map { part ->
        ToldColumns(
            text = part.text,
            heardBy = (part.heardBy as? Hearers.Only)?.people?.map { it.value }?.sorted(),
            speaker = (part.speaker as? Speaker.Person)?.id?.value,
            unnamed = (part.speaker as? Speaker.Unnamed)?.name,
            paragraph = part.opensParagraph,
        )
    },
)

/**
 * The telling these columns hold, or `null` when they cannot be read as one: a part without words is dropped, and
 * a telling left with none, or of a version the beat does not have, is read as untold rather than crash.
 */
private fun TellingColumns.toTelling(): Telling? {
    val told = parts.mapNotNull { part ->
        val text = part.text.trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
        Told(
            text = text,
            heardBy = part.heardBy?.let { ids -> Hearers.Only(ids.mapTo(HashSet(), ::CharacterId)) } ?: Hearers.Present,
            speaker = part.speaker?.let { Speaker.Person(CharacterId(it)) }
                ?: part.unnamed?.takeIf(String::isNotBlank)?.let(Speaker::Unnamed),
            opensParagraph = part.paragraph,
        )
    }
    return told.takeIf { it.isNotEmpty() }?.let(::Telling)
}

/**
 * The story, or `null` when nothing of it can be played: a story always has a beat, so a row without any
 * cannot be shown and is read as missing rather than crash.
 */
internal fun StoredStory.toDomain(): Story? {
    val beats = beats.sortedBy(BeatEntity::position).map { it.toBeat() }
    if (beats.isEmpty()) return null
    val bySlot = characters.sortedBy(StoryCharacterEntity::position).groupBy(StoryCharacterEntity::slot)
    return Story(
        id = StoryId(story.id),
        title = story.title?.takeIf(String::isNotBlank),
        setup = StorySetup(
            genres = story.genres.map { it.toPhrase() },
            twist = story.twist?.toPhrase(),
            protagonist = bySlot[StorySlot.PROTAGONIST]?.firstOrNull()?.toCharacter(),
            tone = story.tone?.toPhrase(),
            setting = story.setting?.toPhrase(),
            limits = ContentLimits(
                desire = desireOf(story.limitDesire),
                violence = violenceOf(story.limitViolence),
                note = story.limitNote,
            ),
            premise = story.premise?.toPhrase(),
            cast = bySlot[StorySlot.CAST].orEmpty().map { it.toCharacter() },
            lore = lore.sortedBy(StoryLoreEntity::position).mapNotNull { it.toCard() },
        ),
        beats = beats,
        guide = story.guide,
        unsent = Unsent(
            turn = story.unsentTurn,
            mode = modeOf(story.unsentMode),
            to = story.unsentTo?.lines()?.filter(String::isNotBlank)?.mapTo(LinkedHashSet(), ::CharacterId).orEmpty(),
            composer = composerOf(beats),
        ),
        style = StoryStyle(
            length = LENGTHS.read(story.styleLength, StoryStyle.Length.Medium),
            dialogue = DIALOGUES.read(story.styleDialogue, StoryStyle.Dialogue.Balanced),
            pace = PACES.read(story.stylePace, StoryStyle.Pace.Steady),
            note = story.authorNote?.takeIf(String::isNotBlank),
        ),
        model = story.modelId?.let(::ModelId),
        spent = amountOf(story.spent) ?: BigDecimal.ZERO,
        // The mark goes with the beat it follows: once that beat is gone, nothing marks where the revision was.
        revisedAfter = story.revisedAfter?.let(::BeatId)?.takeIf { id -> beats.any { it.id == id } },
    )
}

/** An edit of a beat that is no longer there is dropped rather than shown open on nothing. */
private fun StoredStory.composerOf(beats: List<Beat>): Composer? {
    val text = story.composerText ?: return null
    return when (story.composerKind) {
        GUIDE -> Composer.Guide(text)
        REASON -> Composer.Reason(text)
        EDIT ->
            story.composerBeatId
                ?.let(::BeatId)
                ?.takeIf { id -> beats.any { it.id == id } }
                ?.let { Composer.Edit(it, text) }
        else -> null
    }
}

internal object StorySlot {
    const val PROTAGONIST = "protagonist"
    const val CAST = "cast"
}

private const val GUIDE = "guide"
private const val REASON = "reason"
private const val EDIT = "edit"

private val Composer.storageName: String
    get() = when (this) {
        is Composer.Guide -> GUIDE
        is Composer.Reason -> REASON
        is Composer.Edit -> EDIT
    }

private val Beat.Kind.storageName: String
    get() = when (this) {
        Beat.Kind.Opening -> "opening"
        Beat.Kind.Turn -> "turn"
        Beat.Kind.Narration -> "narration"
    }

/** An unknown kind is read as the player's own words, so a model can never be asked to write it again. */
private fun BeatEntity.toBeat(): Beat {
    val kind = Beat.Kind.entries.firstOrNull { it.storageName == kind } ?: Beat.Kind.Turn
    // Versions that do not hold the text shown, or hold one twice, are read as best they can be rather than crash.
    val versions = takes.orEmpty().distinct().takeIf { text in it && it.size > 1 }.orEmpty()
    val mode = if (kind == Beat.Kind.Turn) modeOf(mode) else TurnMode.Do
    val told = versions.ifEmpty { listOf(text) }
    val tellings = tellings.orEmpty().mapNotNull { it.toTelling() }.filter { it.text in told }.distinctBy { it.text }
    return Beat(BeatId(id), kind, text, mode, versions, cost = amountOf(cost), tellings = tellings)
}

/** A stored amount, or `null` for none; one that is not a price is read as none rather than crash. */
private fun amountOf(stored: String?): BigDecimal? = stored?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }

private val TurnMode.storageName: String
    get() = when (this) {
        TurnMode.Do -> "do"
        TurnMode.Say -> "say"
        TurnMode.Think -> "think"
        TurnMode.Story -> "story"
    }

private val LENGTHS = mapOf(
    StoryStyle.Length.Short to "short",
    StoryStyle.Length.Medium to "medium",
    StoryStyle.Length.Long to "long",
)

private val DIALOGUES = mapOf(
    StoryStyle.Dialogue.Sparse to "sparse",
    StoryStyle.Dialogue.Balanced to "balanced",
    StoryStyle.Dialogue.Rich to "rich",
)

private val PACES = mapOf(
    StoryStyle.Pace.Slow to "slow",
    StoryStyle.Pace.Steady to "steady",
    StoryStyle.Pace.Brisk to "brisk",
)

/** The value stored as [name]; none, or one this version does not know, reads as [default]. */
private fun <T> Map<T, String>.read(name: String?, default: T): T =
    entries.firstOrNull { it.value == name }?.key ?: default

/** No mode, or one this version does not know, reads as done: what every turn was before modes. */
private fun modeOf(stored: String?): TurnMode = TurnMode.entries.firstOrNull { it.storageName == stored } ?: TurnMode.Do

/** This row with [card] written over it, keeping how they started: their properties and secret. */
internal fun StoryCharacterEntity.withCard(card: Character): StoryCharacterEntity {
    val stored = toCharacter()
    return card.copy(id = stored.id, properties = stored.properties, secret = stored.secret)
        .toEntity(StoryId(storyId), slot, position)
}

/** This person as the cast's newest member: how they started is left out, since they did not start with the story. */
internal fun Character.newcomerEntity(storyId: StoryId, position: Int): StoryCharacterEntity =
    copy(properties = emptyList(), secret = Secret.None).toEntity(storyId, StorySlot.CAST, position)

private fun Character.toEntity(storyId: StoryId, slot: String, position: Int) = StoryCharacterEntity(
    id = id.value,
    storyId = storyId.value,
    slot = slot,
    position = position,
    role = role,
    name = name,
    // The old single-line columns are left empty: the card column holds what they held.
    age = null,
    gender = null,
    appearance = null,
    personality = personality,
    speech = voice.style,
    voiceLine = null,
    wants = wants,
    flaw = flaw,
    habit = null,
    goodAt = goodAt,
    secretKind = secret.storageName,
    secretText = secret.storedText,
    card = toCardColumns(),
)

private fun StoryCharacterEntity.toCharacter() = Character(
    id = CharacterId(id),
    role = role,
    name = name,
    personality = personality,
    voice = Voice(style = speech),
    wants = wants,
    flaw = flaw,
    goodAt = goodAt,
    secret = secretOf(secretKind, secretText),
).withStoredLists(card, LegacyCardLines(age, gender, appearance, voiceLine, habit))
