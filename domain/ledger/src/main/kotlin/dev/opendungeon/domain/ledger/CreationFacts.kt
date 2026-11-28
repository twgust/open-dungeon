package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.StorySetup

/**
 * How a story stood when it began, as ledger ops: each person's properties and secret, from the setup the
 * player created. They are worked out from the setup each time rather than stored, so the setup stays their one
 * record; their ids are stable, so a correction made later keeps finding its fact.
 *
 * A property is visible: its owner and the protagonist know it from the start, and anyone else learns it on
 * first sharing a scene with its owner. A secret is known to its owner alone, and to the protagonist too when
 * the player wrote it as known.
 */
public object CreationFacts {

    public fun of(setup: StorySetup, you: CharacterId): List<LedgerOp> =
        (listOfNotNull(setup.protagonist) + setup.cast).flatMap { person -> of(person, you) }

    /** The id of the fact [owner]'s property [label] starts as. */
    public fun propertyId(owner: CharacterId, label: String): FactId =
        FactId("start:${owner.value}:${Property.keyOf(label)}")

    /** The id of the fact [owner]'s secret starts as. */
    public fun secretId(owner: CharacterId): FactId = FactId("start:${owner.value}:secret")

    private fun of(person: Character, you: CharacterId): List<LedgerOp> {
        val properties = person.properties.flatMap { property ->
            val fact = Fact(
                id = propertyId(person.id, property.label),
                text = property.value,
                about = setOf(person.id),
                property = property.label,
                audience = Audience.Visible,
            )
            listOf(establish(fact)) + setOf(person.id, you).map { perceive(fact.id, it) }
        }
        val (secret, knowers) = when (val hidden = person.secret) {
            Secret.None -> return properties
            is Secret.Known -> hidden.text to setOf(person.id, you)
            is Secret.Sealed -> hidden.text to setOf(person.id)
        }
        val fact = Fact(secretId(person.id), secret, setOf(person.id), audience = Audience.Private)
        return properties + establish(fact) + knowers.map { perceive(fact.id, it) }
    }

    private fun establish(fact: Fact) = LedgerOp.Establish(OpId(fact.id.value), Source.Creation, fact)

    private fun perceive(fact: FactId, who: CharacterId): LedgerOp {
        val id = "${fact.value}:${who.value}"
        return LedgerOp.Perceive(
            OpId(id),
            Source.Creation,
            Perception(PerceptionId(id), fact, who, Moment.Start, How.FromTheStart),
        )
    }
}
