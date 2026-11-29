package dev.opendungeon.domain.continuity

import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.Entry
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
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.Property

/**
 * Turns a [BeatReading] of [frame]'s beat into ledger ops, all from the scraper of that beat. What does not hold
 * up is left out rather than guessed at: a handle that names no one or no fact shown, a blank claim, a fact the
 * ledger already holds. The player's character perceives every fact recorded, since the player read it, and so does
 * everyone involved in it, present or not.
 *
 * A property replaces the value its owner held under the same label, whatever the reader said it replaced, so
 * "Age" is one line through the whole story however many times it changes.
 */
internal class ReadingOps(private val frame: ReadingFrame, private val ids: IdGenerator, private val read: String) {

    private val source = Source.Scraper(frame.beat)
    private val at = Moment.At(frame.beat)

    /** Handles this reading gave the people it met, to the ids they now have. */
    private val met = HashMap<String, CharacterId>()

    /** What the people this reading met are called, by the handle it gave them, for a fact's text. */
    private val metNames = HashMap<String, String>()

    fun of(reading: BeatReading): List<LedgerOp> = buildList {
        reading.newcomers.forEach { newcomer -> meet(newcomer)?.let(::add) }
        val time = reading.time.clean()?.let(::StoryTime) ?: frame.lastScene?.time
        // Whoever the narration gave a part of their own to was there, whatever the reader made of the scene.
        val present = reading.present.people() + frame.speakers - frame.you
        add(LedgerOp.Scene(op(), source, frame.beat, time, present, read))

        val recorded = HashMap<String, FactId>()
        val replaced = HashSet<FactId>()
        reading.record.forEach { record ->
            val fact = fact(record, replaced) ?: return@forEach
            record.key.clean()?.let { recorded[it.lowercase()] = fact.id }
            fact.replaces?.let(replaced::add)
            add(LedgerOp.Establish(op(), source, fact))
            if (fact.audience == Audience.Public) return@forEach
            // Whoever did, said or went through it knows it, wherever they were: a plan is known to who made it.
            val sure = record.knownBy.people() + record.involved.people() + frame.you
            sure.forEach { add(perceive(fact.id, it, How.Witnessed, Certainty.Sure)) }
            (record.unsureOf.people() - sure).forEach { add(perceive(fact.id, it, How.Witnessed, Certainty.Unsure)) }
        }

        reading.tell.forEach { tell ->
            val entry = frame.fact(tell.fact) ?: return@forEach
            val by = tell.by.clean()?.let(::person)
            val certainty = if (tell.unsure) Certainty.Unsure else Certainty.Sure
            tell.to.people()
                .filterNot { who -> frame.ledger.knows(who, entry.id, frame.before) }
                .forEach { add(perceive(entry.id, it, How.Told(by), certainty)) }
        }
    }

    /**
     * The op that brings [newcomer] into the story, or `null` when there is nobody new: no name and no role, or a
     * name someone in the story already has, whom the reading's handle then names instead.
     */
    private fun meet(newcomer: NewcomerReading): LedgerOp? {
        val handle = newcomer.handle.clean()?.lowercase() ?: return null
        val name = newcomer.name.clean()
        val role = newcomer.role.clean()
        (name ?: role)?.let { metNames[handle] = it }
        val known = name?.let(frame::named)
        if (known != null) {
            met[handle] = known
            return null
        }
        if (name == null && role == null) return null
        // Met before under this name, in an earlier read of this beat or a later beat: the same person, the same id,
        // so what other beats say of them still names them.
        val person = name?.let(frame::metAnywhere) ?: CharacterId(ids.next())
        met[handle] = person
        return LedgerOp.Meet(op(), source, frame.beat, person, name, role)
    }

    /** The fact [record] makes, or `null` when it says nothing new. */
    private fun fact(record: RecordReading, replaced: Set<FactId>): Fact? {
        val text = record.text.clean()?.let(::withNames) ?: return null
        val about = record.about.people()
        // A property belongs to someone; without an owner, it is a plain fact.
        val property = record.property.clean()?.takeIf { about.isNotEmpty() }
        val previous = property?.let { label -> held(about, label) }
        if (previous != null && previous.fact.text.equals(text, ignoreCase = true)) return null
        if (property == null && frame.shown.values.any { it.fact.text.equals(text, ignoreCase = true) }) return null
        val replaces = previous?.id
            ?: record.replaces.clean()?.let(frame::fact)?.id?.takeIf { property == null }
        return Fact(
            id = FactId(ids.next()),
            text = text,
            about = about,
            // The ledger's own spelling of a label it already has, so one property keeps one label.
            property = previous?.fact?.property ?: property,
            since = at,
            replaces = replaces?.takeIf { it !in replaced },
            // A property is someone's alone: what it says of a place or a thing is a plain fact of its own.
            concerns = if (property == null) record.concerns.lore() else emptySet(),
            audience = when {
                record.public -> Audience.Public
                record.visible -> Audience.Visible
                else -> Audience.Private
            },
        )
    }

    /** The property [about] held under [label] before this beat, when they are the ones it is about. */
    private fun held(about: Set<CharacterId>, label: String): Entry? = about.firstNotNullOfOrNull { owner ->
        frame.properties(owner).firstOrNull { entry ->
            entry.fact.about == about && entry.fact.property?.let(Property::keyOf) == Property.keyOf(label)
        }
    }

    private fun perceive(fact: FactId, who: CharacterId, how: How, certainty: Certainty): LedgerOp =
        LedgerOp.Perceive(op(), source, Perception(PerceptionId(ids.next()), fact, who, at, how, certainty))

    private fun op() = OpId(ids.next())

    private fun List<String>.lore(): Set<LoreId> = mapNotNullTo(LinkedHashSet(), frame::loreCard)

    private fun List<String>.people(): Set<CharacterId> = mapNotNullTo(LinkedHashSet(), ::person)

    private fun person(handle: String): CharacterId? = frame.person(handle) ?: met[handle.trim().lowercase()]

    private fun String.clean(): String? = trim().takeIf(String::isNotEmpty)

    /**
     * [text] with every handle the reader wrote into it ("c2", "[new1]", "l3") spelled as what it names: a fact's
     * text goes to the story's writers word for word, and a handle there reads as a name.
     */
    private fun withNames(text: String): String = HANDLE.replace(text) { match ->
        val handle = match.groupValues[1].lowercase()
        frame.cast[handle]?.let { it.name ?: it.role }
            ?: metNames[handle]
            ?: frame.lore[handle]?.name
            ?: match.value
    }

    private companion object {
        /** A cast, newcomer or lore handle as a word of its own, bracketed or not. */
        val HANDLE = Regex("""\[?\b((?:c|new|l)\d+)\b]?""", RegexOption.IGNORE_CASE)
    }
}
