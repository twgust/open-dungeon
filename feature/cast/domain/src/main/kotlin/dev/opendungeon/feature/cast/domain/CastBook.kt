package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * The people of a story, to look at and to change, and the places, things and lore it keeps cards for, to look at;
 * [LoreBook] changes those, and [Removals] takes cards out. Sheets follow the story as it changes, play included.
 * Changes do nothing when what they name is gone.
 */
public interface CastBook {
    public fun people(story: StoryId): Flow<PeopleSheet?>

    /** [person]'s sheet; `null` while the story or the person is missing. */
    public fun person(story: StoryId, person: CharacterId): Flow<PersonSheet?>

    /**
     * Writes [person]'s card over with what [text] says, in the card's own words: see [CardText]. A text that says
     * nothing leaves the card as it was.
     */
    public suspend fun editCard(story: StoryId, person: CharacterId, text: String): Outcome<Unit, StorageError>

    /**
     * Brings someone new into the story's cast, called [name] or known as [role], and gives their id; `null` when
     * both are blank or the story is gone.
     */
    public suspend fun addPerson(story: StoryId, name: String, role: String): Outcome<CharacterId?, StorageError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCastBook(private val stories: StoryRepository, private val ids: IdGenerator) : CastBook {

    override fun people(story: StoryId): Flow<PeopleSheet?> =
        stories.observe(story).map { it?.peopleSheet() }.distinctUntilChanged()

    override fun person(story: StoryId, person: CharacterId): Flow<PersonSheet?> = stories.observe(story).map { read ->
        read?.setup?.people?.firstOrNull { it.id == person }?.let { card ->
            PersonSheet(read.id, person, you = person == read.setup.protagonist?.id, card = card)
        }
    }.distinctUntilChanged()

    override suspend fun editCard(story: StoryId, person: CharacterId, text: String): Outcome<Unit, StorageError> {
        val read = stories.observe(story).first() ?: return done
        if (read.setup.people.none { it.id == person }) return done
        val card = CardText.person(person, text) ?: return done
        return stories.updateCard(story, card)
    }

    override suspend fun addPerson(story: StoryId, name: String, role: String): Outcome<CharacterId?, StorageError> {
        val name = name.trim().takeIf(String::isNotEmpty)
        val role = role.trim().takeIf(String::isNotEmpty)
        if ((name == null && role == null) || stories.observe(story).first() == null) return Outcome.Success(null)
        val card = Character(CharacterId(ids.next()), role = role, name = name)
        return stories.addPerson(story, card).map { card.id }
    }

    private companion object {
        val done: Outcome<Unit, StorageError> = Outcome.Success(Unit)
    }
}

private fun Story.peopleSheet(): PeopleSheet = PeopleSheet(
    story = id,
    title = title,
    people = setup.people.map { person ->
        PersonRow(
            id = person.id,
            you = person.id == setup.protagonist?.id,
            name = person.name,
            role = person.role,
            summary = person.properties.joinToString(" · ") { it.value }.ifEmpty { null },
        )
    },
    lore = setup.lore,
)
