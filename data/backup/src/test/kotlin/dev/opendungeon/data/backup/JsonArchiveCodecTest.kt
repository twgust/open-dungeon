package dev.opendungeon.data.backup

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.domain.backup.Archive
import dev.opendungeon.domain.backup.ArchiveReading
import dev.opendungeon.domain.backup.ArchivedStory
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.domain.story.Unsent
import dev.opendungeon.domain.story.Voice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant

class JsonArchiveCodecTest {

    private val codec = JsonArchiveCodec()

    private val maren = Character(
        id = CharacterId("maren"),
        role = "a disgraced smuggler",
        name = "Maren Kask",
        properties = listOf(Property("Age", "forty"), Property("Has", "the salt key")),
        personality = listOf("wry", "careful"),
        wants = "her ship back",
        flaw = "trusts no one",
        goodAt = "lying",
        voice = Voice("clipped", listOf("Not today."), listOf("hums"), listOf("sorry")),
        habits = listOf(Habit("counts the coins twice", "when she is nervous")),
        features = listOf(Feature("a scar over one eye", pinned = true)),
        secret = Secret.Sealed("She sank the Gull herself"),
    )
    private val ilse =
        Character(
            CharacterId("ilse"),
            name = "Ilse",
            secret = Secret.Known("She can't swim"),
            triggers = "Ilse,the girl",
        )

    private val opening = BeatId("b1")
    private val turn = BeatId("b2")
    private val answer = BeatId("b3")

    private val story = Story(
        id = StoryId("salt"),
        title = "The Salt Key",
        model = ModelId("acme/poet"),
        setup = StorySetup(
            instructions = "Tell it in a hush.",
            essentials = "A salt-punk mystery in a harbour town.\nMaren wants the Gull back.",
            protagonist = maren,
            limits = ContentLimits(ContentLimits.Desire.AllTheWay, ContentLimits.Violence.Shown, "no harm to cats"),
            cast = listOf(ilse),
            lore = listOf(
                LoreCard(LoreId("gull"), LoreKind.Thing, "The Gull", "Maren's ship, sunk", triggers = "gull, ship"),
                LoreCard(LoreId("guild"), LoreKind.Group, "The Salt Guild"),
            ),
        ),
        beats = listOf(
            Beat(opening, Beat.Kind.Opening, "Fog on the quay."),
            Beat(
                turn,
                Beat.Kind.Turn,
                "Where is it?",
                mode = TurnMode.Say,
                cue = Cue(Actor.Player, Act.Say, setOf(ilse.id)),
            ),
            Beat(
                answer,
                Beat.Kind.Narration,
                "Ilse shrugs.",
                takes = listOf("Ilse lies.", "Ilse shrugs."),
                cost = BigDecimal("0.0012"),
                guide = "Ilse is hiding something.",
                cue = Cue(
                    Actor.Narrator,
                    Act.Outcome,
                    setOf(ilse.id),
                    listOf(Roll(Actor.Person(ilse.id), Roll.Result.Partial), Roll(null, Roll.Result.Interruption)),
                ),
                tellings = listOf(
                    Telling(
                        listOf(
                            Told("Ilse", Hearers.You),
                            Told("lies.", Hearers.Only(setOf(ilse.id)), Speaker.Person(ilse.id)),
                        ),
                    ),
                    Telling(
                        listOf(
                            Told("Ilse shrugs.", speaker = Speaker.Unnamed("the harbourmaster"), opensParagraph = true),
                        ),
                    ),
                ),
            ),
        ),
        guide = "Ilse lies.",
        unsent = Unsent(
            "I think she lies",
            TurnMode.Think,
            Composer.Edit(answer, "Ilse shrugs, slowly."),
            scene = setOf(ilse.id),
        ),
        style = StoryStyle(StoryStyle.Length.Long, "Keep it terse", context = 32_000, staging = Staging.Ensemble),
        spent = BigDecimal("0.0030"),
        revisedAfter = answer,
        chronicle = Chronicle(
            listOf(
                Passage(PassageId("p1"), listOf("Maren came back for the Gull."), listOf(opening), "f1"),
                Passage(PassageId("p2"), listOf("Ilse shrugged it off."), listOf(turn, answer), "f2", kept = true),
                Passage(PassageId("p3"), emptyList(), listOf(answer), "f3", arc = true),
            ),
        ),
    )

    private val archive = Archive(
        Instant.fromEpochMilliseconds(1_700_000_000_000),
        listOf(ArchivedStory(story, Instant.fromEpochMilliseconds(1_690_000_000_000))),
    )

    @Test
    fun `a story reads back exactly as it was backed up`() {
        val read = assertIs<ArchiveReading.Read>(codec.decode(codec.encode(archive)))

        assertEquals(archive, read.archive)
        assertEquals(0, read.unreadable)
    }

    @Test
    fun `a story told by its author reads back told by its author`() {
        val authored =
            ArchivedStory(story.copy(style = StoryStyle(staging = Staging.Authored)), archive.stories.single().playedAt)
        val read = assertIs<ArchiveReading.Read>(codec.decode(codec.encode(archive.copy(stories = listOf(authored)))))

        assertEquals(Staging.Authored, read.archive.stories.single().story.style.staging)
    }

    @Test
    fun `one story on its own reads back as it was, always as the same text, and a newer one is not read`() {
        val one = archive.stories.single()
        val text = codec.encodeStory(one)

        assertEquals(one, codec.decodeStory(text))
        assertEquals(text, codec.encodeStory(codec.decodeStory(text)!!))
        assertNull(codec.decodeStory(text.replaceFirst("\"version\":2", "\"version\":3")))
        assertNull(codec.decodeStory("not json"))
    }

    @Test
    fun `a version 1 story's wizard choices are read as its plot essentials`() {
        val text = codec.encodeStory(archive.stories.single())
        val root = Json.parseToJsonElement(text).jsonObject
        val story = root.getValue("story").jsonObject
        val setup = story.getValue("setup").jsonObject
        val legacy = JsonObject(
            setup - "instructions" - "essentials" + mapOf(
                "genres" to Json.parseToJsonElement("""[{"text":"Mystery"},{"text":"salt-punk","own":true}]"""),
                "tone" to Json.parseToJsonElement("""{"text":"told in a hush","own":true}"""),
                "premise" to Json.parseToJsonElement("""{"text":"Maren wants the Gull back.","own":true}"""),
            ),
        )
        val old =
            JsonObject(root + ("version" to JsonPrimitive(1)) + ("story" to JsonObject(story + ("setup" to legacy))))

        val read = assertNotNull(codec.decodeStory(old.toString())).story.setup

        assertEquals("Genre: Mystery, salt-punk\nTone: told in a hush\n\nMaren wants the Gull back.", read.essentials)
        assertEquals("", read.instructions)
    }

    @Test
    fun `every enum value survives the trip`() {
        val beats = TurnMode.entries.mapIndexed { i, mode -> Beat(BeatId("t$i"), Beat.Kind.Turn, "turn $i", mode) }
        val every = ContentLimits.Desire.entries.zip(ContentLimits.Violence.entries).flatMapIndexed { i, (d, v) ->
            StoryStyle.Length.entries.map { length ->
                ArchivedStory(
                    story.copy(
                        id = StoryId("s$i-$length"),
                        beats = story.beats + beats,
                        setup = story.setup.copy(
                            limits = ContentLimits(d, v),
                            lore = LoreKind.entries.map { LoreCard(LoreId(it.name), it, it.name) },
                        ),
                        style = StoryStyle(length),
                        unsent = Unsent(composer = Composer.Guide("go").takeIf { i == 0 } ?: Composer.Reason("no")),
                    ),
                    Instant.fromEpochMilliseconds(0),
                )
            }
        }
        val full = Archive(Instant.fromEpochMilliseconds(0), every)

        assertEquals(full, assertIs<ArchiveReading.Read>(codec.decode(codec.encode(full))).archive)
    }

    @Test
    fun `a story that no longer holds together is left out and counted, and the rest still read`() {
        val text = codec.encode(archive.copy(stories = archive.stories + archive.stories))
        // The second story's beats are emptied: a story always begins with its opening, so it cannot be built.
        val root = Json.parseToJsonElement(text).jsonObject
        val stories = root.getValue("stories").jsonArray
        val emptied = JsonObject(stories[1].jsonObject + ("beats" to JsonArray(emptyList())))
        val broken = JsonObject(root + ("stories" to JsonArray(listOf(stories[0], emptied)))).toString()

        val read = assertIs<ArchiveReading.Read>(codec.decode(broken))
        assertEquals(listOf(story.id), read.archive.stories.map { it.story.id })
        assertEquals(1, read.unreadable)
    }

    @Test
    fun `other JSON is not a backup, and a newer backup is not read`() {
        assertEquals(ArchiveReading.NotABackup, codec.decode("""{"stories": []}"""))
        assertEquals(ArchiveReading.NotABackup, codec.decode("not json"))
        assertEquals(
            ArchiveReading.NotABackup,
            codec.decode("""{"format": "something-else", "version": 1, "madeAt": 0, "stories": []}"""),
        )
        assertEquals(
            ArchiveReading.TooNew,
            codec.decode("""{"format": "open-dungeon-backup", "version": 99, "madeAt": 0, "stories": []}"""),
        )
    }
}
