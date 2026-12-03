package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.CastMember
import dev.opendungeon.domain.story.StoryDraft
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** How the people about to be written for a story are named: its tradition, and the names on offer. */
public data class Naming(val tradition: NameTradition, val offered: NameSample)

/** Settles a story's naming before anyone is written, so the names come from the setting, not the model. */
public interface PrepareNaming {
    /**
     * The tradition [draft]'s people are named in, with a fresh handful of its names on offer, none of them
     * a word of a name anyone in [draft] already has. Fails with [DraftingError.Generation] when the
     * tradition could not be asked for.
     */
    public suspend operator fun invoke(draft: StoryDraft, model: DraftingModel): Outcome<Naming, DraftingError>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultPrepareNaming(private val resolve: ResolveNameTradition, private val sample: SampleNames) :
    PrepareNaming {

    override suspend fun invoke(draft: StoryDraft, model: DraftingModel): Outcome<Naming, DraftingError> =
        when (val tradition = resolve(draft, model)) {
            is Outcome.Failure -> tradition
            is Outcome.Success -> Outcome.Success(Naming(tradition.value, sample(tradition.value, draft.names())))
        }
}

/** Every name already in [this], the player's character's included. */
internal fun StoryDraft.names(): List<String> =
    cast.map(CastMember::character).plus(listOfNotNull(protagonist)).mapNotNull { it.name }

/**
 * The names section of a prompt that writes people: the rule every story follows, then the names on offer
 * and how to choose from them. A story whose tradition offers none gets the genre notes of [guide] instead.
 */
internal class NamingNotes(private val guide: NamingGuide) {

    fun of(draft: StoryDraft, naming: Naming): String {
        val offered = naming.offered
        if (offered.isEmpty) return guide.notes(draft)
        val tradition = naming.tradition
        return buildString {
            append("Names:")
            append("\n- ${guide.rule}")
            append("\n- This story's people are named as in ${tradition.describes}.")
            append("\n- Choose every name from these lists: a first name, and a family name where they would ")
            append(if (tradition.familyFirst) "carry one, said first." else "carry one.")
            append(" Never invent a name or take one from anywhere else.")
            append("\n- Only ")
            if (tradition.check == NameCheck.Medieval) append("someone of strange power, such as a high mage, or ")
            append("someone who is not human may carry a name of their own.")
            append("\n- Women: ${offered.feminine.joinToString(", ")}")
            append("\n- Men: ${offered.masculine.joinToString(", ")}")
            if (offered.family.isNotEmpty()) append("\n- Family names: ${offered.family.joinToString(", ")}")
        }
    }
}
