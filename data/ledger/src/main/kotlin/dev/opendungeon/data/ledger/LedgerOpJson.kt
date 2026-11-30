package dev.opendungeon.data.ledger

import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/*
 * How an op is written into its row's body. The shapes here are storage's own, apart from the domain's, so the
 * domain can be renamed freely while every name below stays as written: a log is kept for as long as its story.
 *
 * A moment is a beat id, or none for the start. Enum values and kinds are fixed storage names.
 */

/** An op as the JSON its row's body holds, which a backup carries as it is, so both keep one format. */
public object LedgerOpJson {
    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "kind"
    }

    public fun encode(op: LedgerOp): String = json.encodeToString(OpBody.serializer(), op.toBody())

    /** The op in [body], or `null` when it cannot be read: one unreadable op never takes the whole log with it. */
    public fun decode(id: String, body: String): LedgerOp? = try {
        json.decodeFromString(OpBody.serializer(), body).toOp(OpId(id))
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        // A fact or perception that no longer meets its own rules.
        null
    }
}

@Serializable
private sealed interface OpBody {
    val source: SourceBody

    @Serializable
    @SerialName("scene")
    data class Scene(
        override val source: SourceBody,
        val beat: String,
        val time: String? = null,
        val present: List<String> = emptyList(),
        val read: String? = null,
    ) : OpBody

    @Serializable
    @SerialName("establish")
    data class Establish(override val source: SourceBody, val fact: FactBody) : OpBody

    @Serializable
    @SerialName("perceive")
    data class Perceive(override val source: SourceBody, val perception: PerceptionBody) : OpBody

    @Serializable
    @SerialName("meet")
    data class Meet(
        override val source: SourceBody,
        val beat: String,
        val person: String,
        val name: String? = null,
        val role: String? = null,
    ) : OpBody

    @Serializable
    @SerialName("amend")
    data class Amend(
        override val source: SourceBody,
        val fact: String,
        val text: String,
        val property: String? = null,
    ) : OpBody

    @Serializable
    @SerialName("redate")
    data class Redate(override val source: SourceBody, val fact: String, val since: String? = null) : OpBody

    @Serializable
    @SerialName("retract")
    data class Retract(override val source: SourceBody, val fact: String) : OpBody

    @Serializable
    @SerialName("unperceive")
    data class Unperceive(override val source: SourceBody, val perception: String) : OpBody

    @Serializable
    @SerialName("confirm")
    data class Confirm(override val source: SourceBody, val perception: String) : OpBody

    @Serializable
    @SerialName("dismiss")
    data class Dismiss(override val source: SourceBody, val op: String) : OpBody

    @Serializable
    @SerialName("pin")
    data class Pin(override val source: SourceBody, val fact: String, val who: String, val pinned: Boolean) : OpBody

    @Serializable
    @SerialName("withdraw")
    data class Withdraw(override val source: SourceBody, val op: String) : OpBody
}

/** Who wrote an op: [kind] is one of the names below, and [beat] is the beat a scraper read. */
@Serializable
private data class SourceBody(val kind: String, val beat: String? = null)

@Serializable
private data class FactBody(
    val id: String,
    val text: String,
    val about: List<String> = emptyList(),
    val property: String? = null,
    val since: String? = null,
    val replaces: String? = null,
    val audience: String = PRIVATE,
    val concerns: List<String> = emptyList(),
    val untrue: Boolean = false,
)

@Serializable
private data class PerceptionBody(
    val id: String,
    val fact: String,
    val who: String,
    val at: String? = null,
    val how: String,
    val toldBy: String? = null,
    val unsure: Boolean = false,
)

private const val CREATION = "creation"
private const val SCRAPER = "scraper"
private const val PLAYER = "player"
private const val ASSISTANT = "assistant"

private const val PUBLIC = "public"
private const val VISIBLE = "visible"
private const val PRIVATE = "private"

private const val WITNESSED = "witnessed"
private const val TOLD = "told"
private const val SAW = "saw"
private const val FROM_THE_START = "from-the-start"

private fun LedgerOp.toBody(): OpBody {
    val source = source.toBody()
    return when (this) {
        is LedgerOp.Scene -> OpBody.Scene(source, beat.value, time?.label, present.map { it.value }.sorted(), read)
        is LedgerOp.Establish -> OpBody.Establish(source, fact.toBody())
        is LedgerOp.Perceive -> OpBody.Perceive(source, perception.toBody())
        is LedgerOp.Meet -> OpBody.Meet(source, beat.value, person.value, name, role)
        is LedgerOp.Amend -> OpBody.Amend(source, fact.value, text, property)
        is LedgerOp.Redate -> OpBody.Redate(source, fact.value, since.toBody())
        is LedgerOp.Retract -> OpBody.Retract(source, fact.value)
        is LedgerOp.Unperceive -> OpBody.Unperceive(source, perception.value)
        is LedgerOp.Confirm -> OpBody.Confirm(source, perception.value)
        is LedgerOp.Dismiss -> OpBody.Dismiss(source, op.value)
        is LedgerOp.Withdraw -> OpBody.Withdraw(source, op.value)
        is LedgerOp.Pin -> OpBody.Pin(source, fact.value, who.value, pinned)
    }
}

private fun OpBody.toOp(id: OpId): LedgerOp? {
    val source = source.toSource() ?: return null
    return when (this) {
        is OpBody.Scene -> LedgerOp.Scene(
            id,
            source,
            BeatId(beat),
            time?.let(::StoryTime),
            present.mapTo(LinkedHashSet(), ::CharacterId),
            read,
        )
        is OpBody.Establish -> LedgerOp.Establish(id, source, fact.toFact())
        is OpBody.Perceive -> perception.toPerception()?.let { LedgerOp.Perceive(id, source, it) }
        is OpBody.Meet -> LedgerOp.Meet(id, source, BeatId(beat), CharacterId(person), name, role)
        is OpBody.Amend -> LedgerOp.Amend(id, source, FactId(fact), text, property)
        is OpBody.Redate -> LedgerOp.Redate(id, source, FactId(fact), momentOf(since))
        is OpBody.Retract -> LedgerOp.Retract(id, source, FactId(fact))
        is OpBody.Unperceive -> LedgerOp.Unperceive(id, source, PerceptionId(perception))
        is OpBody.Confirm -> LedgerOp.Confirm(id, source, PerceptionId(perception))
        is OpBody.Dismiss -> LedgerOp.Dismiss(id, source, OpId(op))
        is OpBody.Withdraw -> LedgerOp.Withdraw(id, source, OpId(op))
        is OpBody.Pin -> LedgerOp.Pin(id, source, FactId(fact), CharacterId(who), pinned)
    }
}

private fun Source.toBody(): SourceBody = when (this) {
    Source.Creation -> SourceBody(CREATION)
    is Source.Scraper -> SourceBody(SCRAPER, beat.value)
    Source.Player -> SourceBody(PLAYER)
    Source.Assistant -> SourceBody(ASSISTANT)
}

/** An unknown source is unreadable: who wrote an op decides what happens to it when its beat goes. */
private fun SourceBody.toSource(): Source? = when (kind) {
    CREATION -> Source.Creation
    SCRAPER -> beat?.let { Source.Scraper(BeatId(it)) }
    PLAYER -> Source.Player
    ASSISTANT -> Source.Assistant
    else -> null
}

private fun Moment.toBody(): String? = when (this) {
    Moment.Start -> null
    is Moment.At -> beat.value
}

private fun momentOf(beat: String?): Moment = beat?.let { Moment.At(BeatId(it)) } ?: Moment.Start

private fun Fact.toBody() = FactBody(
    id = id.value,
    text = text,
    about = about.map { it.value }.sorted(),
    property = property,
    since = since.toBody(),
    replaces = replaces?.value,
    audience = when (audience) {
        Audience.Public -> PUBLIC
        Audience.Visible -> VISIBLE
        Audience.Private -> PRIVATE
    },
    concerns = concerns.map { it.value }.sorted(),
    untrue = untrue,
)

/** An unknown audience reads as private: nobody is wrongly taken to know it. */
private fun FactBody.toFact(): Fact = Fact(
    id = FactId(id),
    text = text,
    about = about.mapTo(LinkedHashSet(), ::CharacterId),
    property = property,
    since = momentOf(since),
    replaces = replaces?.let(::FactId),
    audience = when (audience) {
        PUBLIC -> Audience.Public
        VISIBLE -> Audience.Visible
        else -> Audience.Private
    },
    concerns = concerns.mapTo(LinkedHashSet(), ::LoreId),
    untrue = untrue,
)

private fun Perception.toBody() = PerceptionBody(
    id = id.value,
    fact = fact.value,
    who = who.value,
    at = at.toBody(),
    how = when (how) {
        How.Witnessed -> WITNESSED
        is How.Told -> TOLD
        How.Saw -> SAW
        How.FromTheStart -> FROM_THE_START
    },
    toldBy = (how as? How.Told)?.by?.value,
    unsure = certainty == Certainty.Unsure,
)

/** An unknown way of knowing is unreadable rather than guessed: it decides what the person is shown to know. */
private fun PerceptionBody.toPerception(): Perception? {
    val how = when (how) {
        WITNESSED -> How.Witnessed
        TOLD -> How.Told(toldBy?.let(::CharacterId))
        SAW -> How.Saw
        FROM_THE_START -> How.FromTheStart
        else -> return null
    }
    return Perception(
        id = PerceptionId(id),
        fact = FactId(fact),
        who = CharacterId(who),
        at = momentOf(at),
        how = how,
        certainty = if (unsure) Certainty.Unsure else Certainty.Sure,
    )
}
