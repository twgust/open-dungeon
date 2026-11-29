package dev.opendungeon.data.backup

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.data.ledger.LedgerOpJson
import dev.opendungeon.domain.backup.Archive
import dev.opendungeon.domain.backup.ArchiveCodec
import dev.opendungeon.domain.backup.ArchiveReading
import dev.opendungeon.domain.backup.ArchivedStory
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.Unsent
import dev.opendungeon.domain.story.Voice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.math.BigDecimal
import kotlin.time.Instant

/**
 * A backup as one JSON document. Each story is read on its own, so one that no longer holds together is left out
 * and counted rather than lose the rest; each ledger op the same way, as the database reads its log.
 */
@Inject
@ContributesBinding(AppScope::class)
public class JsonArchiveCodec : ArchiveCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** One story kept elsewhere is read by the app, not the player, so it is written without spaces. */
    private val compact = Json { ignoreUnknownKeys = true }

    override fun encode(archive: Archive): String = json.encodeToString(
        ArchiveBody.serializer(),
        ArchiveBody(
            format = ArchiveBody.FORMAT,
            version = ArchiveBody.VERSION,
            madeAt = archive.madeAt.toEpochMilliseconds(),
            stories = archive.stories.map { json.encodeToJsonElement(StoryBody.serializer(), it.toBody()) },
        ),
    )

    override fun decode(text: String): ArchiveReading {
        val body = try {
            json.decodeFromString(ArchiveBody.serializer(), text)
        } catch (_: SerializationException) {
            return ArchiveReading.NotABackup
        } catch (_: IllegalArgumentException) {
            return ArchiveReading.NotABackup
        }
        if (body.format != ArchiveBody.FORMAT) return ArchiveReading.NotABackup
        if (body.version > ArchiveBody.VERSION) return ArchiveReading.TooNew
        val stories = body.stories.map(::storyOf)
        return ArchiveReading.Read(
            Archive(Instant.fromEpochMilliseconds(body.madeAt), stories.filterNotNull()),
            unreadable = stories.count { it == null },
        )
    }

    override fun encodeStory(story: ArchivedStory): String =
        compact.encodeToString(StoryRecord.serializer(), StoryRecord(ArchiveBody.VERSION, story.toBody()))

    override fun decodeStory(text: String): ArchivedStory? {
        val record = try {
            compact.decodeFromString(StoryRecord.serializer(), text)
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (record.version > ArchiveBody.VERSION) return null
        return storyOf(compact.encodeToJsonElement(StoryBody.serializer(), record.story))
    }

    /** The story in [element], or `null` when it does not hold together. */
    private fun storyOf(element: JsonElement): ArchivedStory? = try {
        json.decodeFromJsonElement(StoryBody.serializer(), element).toArchived()
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        // A story, beat or card that no longer meets its own rules, or an amount that is not a number.
        null
    }

    private fun ArchivedStory.toBody(): StoryBody = StoryBody(
        id = story.id.value,
        title = story.title,
        model = story.model?.value,
        playedAt = playedAt.toEpochMilliseconds(),
        setup = story.setup.toBody(),
        beats = story.beats.map { it.toBody() },
        guide = story.guide,
        unsent = story.unsent.toBody(),
        style = StyleBody(
            length = ArchiveNames.lengths.of(story.style.length),
            dialogue = ArchiveNames.dialogues.of(story.style.dialogue),
            pace = ArchiveNames.paces.of(story.style.pace),
            note = story.style.note,
        ),
        spent = story.spent.toPlainString(),
        revisedAfter = story.revisedAfter?.value,
        log = log.map { OpRecord(it.id.value, json.parseToJsonElement(LedgerOpJson.encode(it))) },
    )

    private fun StoryBody.toArchived(): ArchivedStory {
        val beats = beats.map { it.toBeat() }
        val story = Story(
            id = StoryId(id),
            setup = setup.toSetup(),
            beats = beats,
            guide = guide,
            unsent = unsent.toUnsent(beats),
            title = title?.takeIf(String::isNotBlank),
            style = StoryStyle(
                length = ArchiveNames.lengths.read(style.length),
                dialogue = ArchiveNames.dialogues.read(style.dialogue),
                pace = ArchiveNames.paces.read(style.pace),
                note = style.note?.takeIf(String::isNotBlank),
            ),
            model = model?.let(::ModelId),
            spent = BigDecimal(spent),
            revisedAfter = revisedAfter?.let(::BeatId)?.takeIf { id -> beats.any { it.id == id } },
        )
        val ops = log.mapNotNull { LedgerOpJson.decode(it.id, it.op.toString()) }
        return ArchivedStory(story, Instant.fromEpochMilliseconds(playedAt), ops)
    }

    private fun StorySetup.toBody() = SetupBody(
        genres = genres.map { it.toBody() },
        twist = twist?.toBody(),
        protagonist = protagonist?.toBody(),
        tone = tone?.toBody(),
        setting = setting?.toBody(),
        premise = premise?.toBody(),
        limits = LimitsBody(
            desire = ArchiveNames.desires.of(limits.desire),
            violence = ArchiveNames.violences.of(limits.violence),
            note = limits.note,
        ),
        cast = cast.map { it.toBody() },
        lore = lore.map { LoreBody(it.id.value, ArchiveNames.lore.of(it.kind), it.name, it.description) },
    )

    private fun SetupBody.toSetup() = StorySetup(
        genres = genres.map { it.toPhrase() },
        twist = twist?.toPhrase(),
        protagonist = protagonist?.toCharacter(),
        tone = tone?.toPhrase(),
        setting = setting?.toPhrase(),
        limits = ContentLimits(
            desire = ArchiveNames.desires.read(limits.desire),
            violence = ArchiveNames.violences.read(limits.violence),
            note = limits.note?.takeIf(String::isNotBlank),
        ),
        premise = premise?.toPhrase(),
        cast = cast.map { it.toCharacter() },
        lore = lore.map { LoreCard(LoreId(it.id), ArchiveNames.lore.read(it.kind), it.name, it.description) },
    )

    private fun Phrase.toBody() = PhraseBody(text, own = this is Phrase.Own)

    /** Blank own words cannot be built, so they read back as offered, as the database's do. */
    private fun PhraseBody.toPhrase(): Phrase = if (own && text.isNotBlank()) Phrase.Own(text) else Phrase.Offered(text)

    private fun Character.toBody() = PersonBody(
        id = id.value,
        role = role,
        name = name,
        properties = properties.map { PropertyBody(it.label, it.value) },
        personality = personality,
        wants = wants,
        flaw = flaw,
        goodAt = goodAt,
        voice = VoiceBody(voice.style, voice.examples, voice.tics, voice.neverSays),
        habits = habits.map { HabitBody(it.behaviour, it.trigger) },
        features = features.map { FeatureBody(it.text, it.pinned) },
        secret = when (val kept = secret) {
            Secret.None -> null
            is Secret.Known -> SecretBody(kept.text, sealed = false)
            is Secret.Sealed -> SecretBody(kept.text, sealed = true)
        },
    )

    private fun PersonBody.toCharacter() = Character(
        id = CharacterId(id),
        role = role,
        name = name,
        properties = properties.map { Property(it.label, it.value) },
        personality = personality,
        wants = wants,
        flaw = flaw,
        goodAt = goodAt,
        voice = Voice(voice.style, voice.examples, voice.tics, voice.neverSays),
        habits = habits.map { Habit(it.behaviour, it.trigger) },
        features = features.map { Feature(it.text, it.pinned) },
        secret = when {
            secret == null -> Secret.None
            secret.sealed -> Secret.Sealed(secret.text)
            else -> Secret.Known(secret.text)
        },
    )

    private fun Beat.toBody() = BeatBody(
        id = id.value,
        kind = ArchiveNames.kinds.of(kind),
        text = text,
        mode = ArchiveNames.modes.of(mode).takeIf { kind == Beat.Kind.Turn },
        takes = takes,
        cost = cost?.toPlainString(),
        tellings = tellings.map { telling -> TellingBody(telling.parts.map { it.toBody() }) },
    )

    private fun Told.toBody() = ToldBody(
        text = text,
        heardBy = (heardBy as? Hearers.Only)?.people?.map { it.value }?.sorted(),
        speaker = (speaker as? Speaker.Person)?.id?.value,
        unnamed = (speaker as? Speaker.Unnamed)?.name,
        paragraph = opensParagraph,
    )

    /** A part without words is dropped; a telling left with none, or of a version the beat lacks, is read as none. */
    private fun TellingBody.toTelling(versions: List<String>): Telling? {
        val told = parts.mapNotNull { part ->
            val words = part.text.trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            Told(
                text = words,
                heardBy = part.heardBy?.let { ids -> Hearers.Only(ids.mapTo(HashSet(), ::CharacterId)) }
                    ?: Hearers.Present,
                speaker = part.speaker?.let { Speaker.Person(CharacterId(it)) }
                    ?: part.unnamed?.takeIf(String::isNotBlank)?.let(Speaker::Unnamed),
                opensParagraph = part.paragraph,
            )
        }
        return told.takeIf { it.isNotEmpty() }?.let(::Telling)?.takeIf { it.text in versions }
    }

    private fun BeatBody.toBeat(): Beat {
        val kind = ArchiveNames.kinds.read(kind)
        return Beat(
            id = BeatId(id),
            kind = kind,
            text = text,
            mode = if (kind == Beat.Kind.Turn) ArchiveNames.modes.read(mode) else ArchiveNames.modes.read(null),
            takes = takes,
            cost = cost?.let(::BigDecimal),
            tellings = tellings.mapNotNull { it.toTelling(takes.ifEmpty { listOf(text) }) }.distinctBy { it.text },
        )
    }

    private fun Unsent.toBody() = UnsentBody(
        turn = turn,
        mode = ArchiveNames.modes.of(mode),
        to = to.map { it.value },
        composer = when (val open = composer) {
            null -> null
            is Composer.Guide -> ComposerBody(ArchiveNames.GUIDE, open.text)
            is Composer.Reason -> ComposerBody(ArchiveNames.REASON, open.text)
            is Composer.Edit -> ComposerBody(ArchiveNames.EDIT, open.text, open.beat.value)
        },
    )

    /** An edit of a beat that is not in the story is dropped rather than open on nothing. */
    private fun UnsentBody.toUnsent(beats: List<Beat>) = Unsent(
        turn = turn,
        mode = ArchiveNames.modes.read(mode),
        to = to.filter(String::isNotBlank).mapTo(LinkedHashSet(), ::CharacterId),
        composer = composer?.let { open ->
            when (open.kind) {
                ArchiveNames.GUIDE -> Composer.Guide(open.text)
                ArchiveNames.REASON -> Composer.Reason(open.text)
                ArchiveNames.EDIT -> open.beat?.let(::BeatId)?.takeIf { id -> beats.any { it.id == id } }
                    ?.let { Composer.Edit(it, open.text) }
                else -> null
            }
        },
    )
}
