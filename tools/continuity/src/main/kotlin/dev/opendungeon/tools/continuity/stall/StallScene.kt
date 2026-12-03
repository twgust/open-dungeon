package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.LegacySetup
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.TurnMode
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * A scene built to stall: a story seeded up to a moment of pressure (a prisoner breaking out, an ultimatum, a fire
 * dying with wolves out in the dark), which the app then writes on beat by beat while a simulated player answers.
 * Nothing in it scripts what happens next. It only sets where the story stands and how the player plays, so a
 * narrator that circles the threat instead of letting it land shows up over the rounds.
 */
@Serializable
internal data class StallScene(
    val id: String,
    val title: String,
    val premise: String,
    val setting: String? = null,
    val tone: String? = null,
    val genres: List<String> = emptyList(),
    val violence: Violence = Violence.Felt,
    val protagonist: Person,
    val cast: List<Person> = emptyList(),
    /** The story so far, oldest first: an opening, then turns and the beats that answered them. */
    val seed: List<SeedBeat>,
    /** How the simulated player plays their character, in a player's own words. Never shown to the narrator. */
    val player: String,
    /** How many turns the simulated player takes, each answered by a beat. */
    val rounds: Int = DEFAULT_ROUNDS,
) {
    init {
        require(seed.isNotEmpty() && seed.first().kind == SeedKind.Opening) { "$id: a story begins with its opening" }
        require(seed.drop(1).none { it.kind == SeedKind.Opening }) { "$id: a story has one opening" }
        require(seed.last().kind != SeedKind.Turn) { "$id: the seed ends on the story, for the player to answer" }
        require(rounds > 0) { "$id: at least one round is played" }
        val ids = (cast + protagonist).map { it.id }
        require(ids.size == ids.toSet().size) { "$id: everyone has their own id" }
    }

    /** The story as the app holds it when play takes over: setup, cards and seeded beats. */
    fun story(): Story = Story(
        id = StoryId(id),
        setup = StorySetup(
            // Scenes keep the wizard's fields, so a scene file reads as the app reads a story made before the parts.
            essentials = StorySetup.essentials(LegacySetup.essentials(genres, twist = null, tone, setting, premise)),
            protagonist = protagonist.character(),
            limits = ContentLimits(violence = violence.limit),
            cast = cast.map { it.character() },
        ),
        beats = seed.mapIndexed { index, beat -> beat.beat(BeatId("seed-$index")) },
        title = title,
    )

    @Serializable
    data class Person(
        val id: String,
        val name: String? = null,
        val role: String,
        val personality: List<String> = emptyList(),
        val wants: String? = null,
        val flaw: String? = null,
    ) {
        fun character(): Character = Character(
            id = CharacterId(id),
            role = role,
            name = name,
            personality = personality,
            wants = wants,
            flaw = flaw,
        )
    }

    @Serializable
    data class SeedBeat(val kind: SeedKind, val text: String, val mode: Mode = Mode.Do) {
        fun beat(id: BeatId): Beat = when (kind) {
            SeedKind.Opening -> Beat(id, Beat.Kind.Opening, text)
            SeedKind.Story -> Beat(id, Beat.Kind.Narration, text)
            SeedKind.Turn -> Beat(id, Beat.Kind.Turn, text, mode.turn)
        }
    }

    @Serializable
    enum class SeedKind {
        @SerialName("opening")
        Opening,

        /** A beat the narrator wrote. */
        @SerialName("story")
        Story,

        /** A turn the player took. */
        @SerialName("turn")
        Turn,
    }

    /** How a turn is meant, as the play screen's mode picker names it. */
    @Serializable
    enum class Mode(val turn: TurnMode) {
        @SerialName("do")
        Do(TurnMode.Do),

        @SerialName("say")
        Say(TurnMode.Say),

        @SerialName("think")
        Think(TurnMode.Think),
    }

    @Serializable
    enum class Violence(val limit: ContentLimits.Violence) {
        @SerialName("offstage")
        Offstage(ContentLimits.Violence.Offstage),

        @SerialName("felt")
        Felt(ContentLimits.Violence.Felt),

        @SerialName("shown")
        Shown(ContentLimits.Violence.Shown),
    }

    companion object {
        const val DEFAULT_ROUNDS: Int = 6

        /** The scenes that ship with the harness, by the name `stalls` accepts. */
        val BUNDLED: List<String> = listOf("cell", "ultimatum", "wolves", "vault")

        @OptIn(ExperimentalSerializationApi::class)
        private val json = Json { explicitNulls = false }

        /** @throws SerializationException when [text] is no scene; IllegalArgumentException when it breaks a rule. */
        fun decode(text: String): StallScene = json.decodeFromString(serializer(), text)

        /** The bundled scene called [name], or `null` when none is. */
        fun bundled(name: String): StallScene? =
            StallScene::class.java.getResource("/stalls/$name.json")?.readText()?.let(::decode)
    }
}
