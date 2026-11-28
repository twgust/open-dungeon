package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.first

/** A story's people as they stand now, for prompts that write what comes next. */
public interface PeopleNow {
    /**
     * [story] with each person's properties as its ledger holds them at its latest point: the age, looks or
     * whereabouts the story has given them since it began, under their own labels. Everything else on their
     * cards is as the player wrote it. A ledger that cannot be read leaves the story as it began.
     */
    public suspend operator fun invoke(story: Story): Story
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultPeopleNow(private val ledgers: LedgerRepository) : PeopleNow {
    override suspend fun invoke(story: Story): Story {
        val ledger = DefaultStoryLedgers.fold(story, ledgers.log(story.id).first())
        return story.copy(setup = story.setup.asOf(ledger))
    }
}

/** This setup with each person's properties as [ledger] holds them at [at]. */
public fun StorySetup.asOf(ledger: Ledger, at: Point = ledger.now): StorySetup {
    fun Character.now(): Character = copy(
        properties = ledger.properties(id, at)
            .mapNotNull { entry -> entry.fact.property?.let { Property(it, entry.fact.text) } }
            // Two facts under one label are two people's shared property and one's own; the first set wins.
            .distinctBy(Property::key),
    )
    return copy(protagonist = protagonist?.now(), cast = cast.map { it.now() })
}
