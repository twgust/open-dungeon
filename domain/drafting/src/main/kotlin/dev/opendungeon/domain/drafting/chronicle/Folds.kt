package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryRepository

/**
 * How far a chronicle may grow before its oldest lines are folded, in two tiers: the lines read from the story,
 * events, fold into arcs; once arcs pile up, the oldest fold again into one. Only the model's own passages fold: the
 * player's are kept as written, and break the runs that fold around them.
 */
internal data class FoldRules(
    /** Past this many event lines, the oldest fold. */
    val eventsAbove: Int,
    /** About how many event lines fold into one arc. */
    val eventFold: Int,
    /** Past this many arcs, the oldest fold. */
    val arcsAbove: Int,
    /** How many arcs fold into one. */
    val arcFold: Int,
) {
    companion object {
        /** As the chronicle is kept: about a dozen recent events under at most half a dozen arcs. */
        val Keeping: FoldRules = FoldRules(eventsAbove = 12, eventFold = 6, arcsAbove = 6, arcFold = 3)

        /** When the player asks for it shorter now: a few recent events under a few arcs. */
        val Condensing: FoldRules = FoldRules(eventsAbove = 4, eventFold = 3, arcsAbove = 3, arcFold = 2)
    }
}

/** Choosing what to fold and folding it, the same for the keeper as for the player asking. */
internal object Folds {

    /** The passages of [current], in story order, to fold next under [rules]; `null` when nothing needs folding. */
    fun next(current: List<Passage>, rules: FoldRules): List<Passage>? {
        val events = current.filter(::isEvent)
        if (events.sumOf { it.lines.size } > rules.eventsAbove) {
            oldestRun(current, ::isEvent, rules.eventFold)?.let { return it }
        }
        val arcs = current.filter(::isArc)
        return if (arcs.size > rules.arcsAbove) oldestRun(current, ::isArc, rules.arcFold) else null
    }

    /**
     * Folds [run] of [story]'s chronicle into one arc with [model]: `true` once kept, `false` when the chronicle
     * changed meanwhile and nothing was written.
     */
    suspend fun fold(
        story: Story,
        run: List<Passage>,
        model: AiModel,
        stories: StoryRepository,
        chronicler: Chronicler,
        ids: IdGenerator,
    ): Outcome<Boolean, ChronicleError> {
        val beats = run.flatMap(Passage::beats)
        val byId = story.beats.associateBy(Beat::id)
        val current = story.chronicle.current(story.beats)
        val earlier = current.takeWhile { it != run.first() }.flatMap(Passage::lines).takeLast(EARLIER_LINES)
        val lines = run.flatMap(Passage::lines)
        return when (val folded = chronicler.fold(story.id, story.setup, earlier, lines, model)) {
            is Outcome.Failure -> Outcome.Failure(ChronicleError.Drafting(folded.error))
            is Outcome.Success -> {
                val fingerprint = Passage.fingerprintOf(beats.map(byId::getValue))
                val arc = Passage(PassageId(ids.next()), listOf(folded.value), beats, fingerprint, arc = true)
                when (val edited = stories.editChronicle(story.id, listOf(arc), run.map(Passage::id), run)) {
                    is Outcome.Failure -> Outcome.Failure(ChronicleError.Storage(edited.error))
                    is Outcome.Success -> edited
                }
            }
        }
    }

    /** What a fold of [run] in [story] is known by, to tell whether it was asked for before. */
    fun keyOf(story: Story, run: List<Passage>): String {
        val byId = story.beats.associateBy(Beat::id)
        return "fold:" + Passage.fingerprintOf(run.flatMap(Passage::beats).map(byId::getValue))
    }

    /**
     * The oldest passages of the first run of [current] that [belongs] holds unbroken, holding [lines] lines between
     * them; `null` when no run holds that many.
     */
    private fun oldestRun(current: List<Passage>, belongs: (Passage) -> Boolean, lines: Int): List<Passage>? {
        val runs = current.fold(listOf(emptyList<Passage>())) { runs, passage ->
            if (belongs(passage)) runs.dropLast(1) + listOf(runs.last() + passage) else runs + listOf(emptyList())
        }
        return runs.firstNotNullOfOrNull { run -> oldest(run, lines) }
    }

    private fun oldest(run: List<Passage>, lines: Int): List<Passage>? {
        var held = 0
        val taken = run.takeWhile { passage -> (held < lines).also { if (it) held += passage.lines.size } }
        return taken.takeIf { held >= lines }
    }

    private fun isEvent(passage: Passage): Boolean = !passage.arc && !passage.kept

    private fun isArc(passage: Passage): Boolean = passage.arc && !passage.kept

    /** The latest lines a fold or a read is given, so it carries on from them and never says again what they say. */
    const val EARLIER_LINES: Int = 24
}
