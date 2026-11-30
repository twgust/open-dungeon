package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.ledger.StoryLedgers
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** How a change to what is true is meant. The sheet always asks, since the two mean different stories. */
public enum class Verb {
    /** The record was wrong: it was always so. Nothing happens in the story. */
    FixTheRecord,

    /** It changes now, at the story's latest beat; what it was before stays in the past. */
    FromNowOn,
}

/** Since when someone knows what is added to what they know. */
public enum class KnownSince {
    /** From before the story began: they always knew it. */
    AllAlong,

    /** From the story's latest beat: someone told them, the story does not say who. */
    Now,
}

/**
 * Something the player adds to what someone knows, in their own words. It is [about] one of the sheet's
 * [PersonSheet.aboutChoices], or nobody in particular when `null`. A true one is a fact of the story that only they
 * know until others learn it; an [untrue] one is a belief, theirs alone, which the story never makes so.
 */
public data class NewKnowledge(
    val text: String,
    val about: Subject?,
    val untrue: Boolean,
    val since: KnownSince,
    val pinned: Boolean,
)

/**
 * The people of a story, to look at and to change, and the places, things and lore it keeps cards for, to look at;
 * [LoreBook] changes those, and [Removals] takes facts, knowings and cards out. Sheets follow the story and its ledger
 * as both change, play included. Every change is the player's and goes into the ledger log or the card; nothing is
 * overwritten that the story could still need. Changes do nothing when what they name is gone.
 */
public interface CastBook {
    public fun people(story: StoryId): Flow<PeopleSheet?>

    /**
     * [person]'s sheet at the point of order [at], or at the latest one when [at] is `null`. With [authorView],
     * spoilers and sealed secrets show their words. `null` while the story or the person is missing.
     */
    public fun person(story: StoryId, person: CharacterId, at: Int?, authorView: Boolean): Flow<PersonSheet?>

    /**
     * Writes [text] over [person]'s card. How they started, their properties and secret, is left to the ledger. Someone
     * met in play has no card yet: writing one keeps them, and from then on they are cast like anyone the setup named.
     */
    public suspend fun editCard(story: StoryId, person: CharacterId, text: CardText): Outcome<Unit, StorageError>

    /**
     * Brings someone new into the story's cast, called [name] or known as [role], and gives their id; `null` when
     * both are blank or the story is gone. What becomes true of them is the story's, or the player's on their sheet.
     */
    public suspend fun addPerson(story: StoryId, name: String, role: String): Outcome<CharacterId?, StorageError>

    /**
     * Sets [person]'s property [label] to [value]. Fixing the record rewords the value they hold now, or, when
     * they have none, gives it to them from the start. From now on, it starts holding at the latest beat and the
     * old value, if any, stays as what it was.
     */
    public suspend fun setProperty(
        story: StoryId,
        person: CharacterId,
        label: String,
        value: String,
        verb: Verb,
    ): Outcome<Unit, StorageError>

    /** [person] knew [fact] from when it began to hold. */
    public suspend fun knewAllAlong(story: StoryId, person: CharacterId, fact: FactId): Outcome<Unit, StorageError>

    /** [person] learns [fact] now, at the story's latest beat. */
    public suspend fun learnsNow(story: StoryId, person: CharacterId, fact: FactId): Outcome<Unit, StorageError>

    /**
     * Adds [knowledge] to what [person] knows. Nothing is added when its words are blank, when what it is about is
     * not in the story, or when it is a belief of the player's character: the story is told through them, and a
     * belief of theirs would be told as true.
     */
    public suspend fun addKnowledge(
        story: StoryId,
        person: CharacterId,
        knowledge: NewKnowledge,
    ): Outcome<Unit, StorageError>

    /**
     * Keeps [fact] always in [person]'s mind, or no longer when not [pinned]: it goes into everything they are given
     * to speak from, the narrator's too for the player's character. Only what they know can be pinned.
     */
    public suspend fun pin(
        story: StoryId,
        person: CharacterId,
        fact: FactId,
        pinned: Boolean,
    ): Outcome<Unit, StorageError>

    /** An unsure perception was real. */
    public suspend fun confirm(story: StoryId, perception: PerceptionId): Outcome<Unit, StorageError>

    /** The player has seen that [op] lost its place and lets it go; the story is as it was. */
    public suspend fun dismiss(story: StoryId, op: OpId): Outcome<Unit, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCastBook(
    private val ledgers: StoryLedgers,
    private val logs: LedgerRepository,
    private val stories: StoryRepository,
    private val ids: IdGenerator,
) : CastBook {

    override fun people(story: StoryId): Flow<PeopleSheet?> =
        ledgers(story).map { read -> read?.let(SheetViews::people) }.distinctUntilChanged()

    override fun person(story: StoryId, person: CharacterId, at: Int?, authorView: Boolean): Flow<PersonSheet?> =
        ledgers(story).map { read ->
            read?.let { SheetViews.person(it, person, at, authorView) }
        }.distinctUntilChanged()

    override suspend fun editCard(story: StoryId, person: CharacterId, text: CardText): Outcome<Unit, StorageError> {
        val read = current(story) ?: return done
        val card = read.story.setup.people.firstOrNull { it.id == person } ?: return done
        return if (person in
            read.met
        ) {
            stories.addPerson(story, text.applyTo(card))
        } else {
            stories.updateCard(story, text.applyTo(card))
        }
    }

    override suspend fun addPerson(story: StoryId, name: String, role: String): Outcome<CharacterId?, StorageError> {
        if ((name.isBlank() && role.isBlank()) || current(story) == null) return Outcome.Success(null)
        val card = CardText(name = name, role = role).applyTo(Character(CharacterId(ids.next())))
        return stories.addPerson(story, card).map { card.id }
    }

    override suspend fun setProperty(
        story: StoryId,
        person: CharacterId,
        label: String,
        value: String,
        verb: Verb,
    ): Outcome<Unit, StorageError> {
        val text = value.trim().takeIf(String::isNotEmpty) ?: return done
        val name = label.trim().takeIf(String::isNotEmpty) ?: return done
        val read = current(story) ?: return done
        if (read.story.setup.people.none { it.id == person }) return done
        val ledger = read.ledger
        val held = ledger.properties(person).firstOrNull { entry ->
            entry.fact.about == setOf(person) && entry.fact.property?.let(Property::keyOf) == Property.keyOf(name)
        }
        val ops = when {
            held != null && held.fact.text == text && held.fact.property == name -> return done
            verb == Verb.FixTheRecord && held != null -> listOf(
                LedgerOp.Amend(op(), Source.Player, held.id, text, name),
            )
            else -> {
                val since = if (verb == Verb.FixTheRecord) Moment.Start else ledger.now.moment
                val fact = Fact(
                    id = FactId(ids.next()),
                    text = text,
                    about = setOf(person),
                    property = held?.fact?.property ?: name,
                    since = since,
                    replaces = held?.id,
                    audience = Audience.Visible,
                )
                listOf(LedgerOp.Establish(op(), Source.Player, fact), perceive(fact.id, read.you, since, How.Witnessed))
            }
        }
        return logs.append(story, ops)
    }

    override suspend fun knewAllAlong(story: StoryId, person: CharacterId, fact: FactId): Outcome<Unit, StorageError> {
        val entry = current(story)?.ledger?.entry(fact) ?: return done
        val how = if (entry.since.moment == Moment.Start) How.FromTheStart else How.Witnessed
        return logs.append(story, listOf(perceive(fact, person, entry.since.moment, how)))
    }

    override suspend fun learnsNow(story: StoryId, person: CharacterId, fact: FactId): Outcome<Unit, StorageError> {
        val ledger = current(story)?.ledger ?: return done
        if (ledger.entry(fact) == null) return done
        return logs.append(story, listOf(perceive(fact, person, ledger.now.moment, How.Told())))
    }

    override suspend fun addKnowledge(
        story: StoryId,
        person: CharacterId,
        knowledge: NewKnowledge,
    ): Outcome<Unit, StorageError> {
        val text = knowledge.text.trim().takeIf(String::isNotEmpty) ?: return done
        val read = current(story) ?: return done
        val setup = read.story.setup
        if (setup.people.none { it.id == person } || (knowledge.untrue && person == read.you)) return done
        val about = when (val subject = knowledge.about) {
            is Subject.Person -> setup.people.firstOrNull { it.id == subject.id } ?: return done
            else -> null
        }
        val card = when (val subject = knowledge.about) {
            is Subject.Lore -> setup.lore.firstOrNull { it.id == subject.id } ?: return done
            else -> null
        }
        val fact = Fact(
            id = FactId(ids.next()),
            text = text,
            about = setOfNotNull(about?.id),
            concerns = setOfNotNull(card?.id),
            untrue = knowledge.untrue,
        )
        val learned = when (knowledge.since) {
            KnownSince.AllAlong -> perceive(fact.id, person, Moment.Start, How.FromTheStart)
            KnownSince.Now -> perceive(fact.id, person, read.ledger.now.moment, How.Told())
        }
        val pin = LedgerOp.Pin(op(), Source.Player, fact.id, person, pinned = true).takeIf { knowledge.pinned }
        return logs.append(story, listOfNotNull(LedgerOp.Establish(op(), Source.Player, fact), learned, pin))
    }

    override suspend fun pin(
        story: StoryId,
        person: CharacterId,
        fact: FactId,
        pinned: Boolean,
    ): Outcome<Unit, StorageError> {
        val ledger = current(story)?.ledger ?: return done
        if (!ledger.knows(person, fact, includeUnsure = true) || (fact in ledger.pinned(person)) == pinned) return done
        return logs.append(story, listOf(LedgerOp.Pin(op(), Source.Player, fact, person, pinned)))
    }

    override suspend fun confirm(story: StoryId, perception: PerceptionId): Outcome<Unit, StorageError> =
        logs.append(story, listOf(LedgerOp.Confirm(op(), Source.Player, perception)))

    override suspend fun dismiss(story: StoryId, op: OpId): Outcome<Unit, StorageError> =
        logs.append(story, listOf(LedgerOp.Dismiss(op(), Source.Player, op)))

    private suspend fun current(story: StoryId): StoryLedger? = ledgers(story).first()

    private fun perceive(fact: FactId, who: CharacterId, at: Moment, how: How): LedgerOp =
        LedgerOp.Perceive(op(), Source.Player, Perception(PerceptionId(ids.next()), fact, who, at, how))

    private fun op() = OpId(ids.next())

    private companion object {
        val done: Outcome<Unit, StorageError> = Outcome.Success(Unit)
    }
}
