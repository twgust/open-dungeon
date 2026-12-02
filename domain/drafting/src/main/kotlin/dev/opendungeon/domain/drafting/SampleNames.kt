package dev.opendungeon.domain.drafting

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlin.random.Random

/** Names a model is offered to choose from: first names by gender, and family names. */
public data class NameSample(val feminine: List<String>, val masculine: List<String>, val family: List<String>) {

    /** Whether there is nothing to choose from, as in a tradition that only guards against worn names. */
    val isEmpty: Boolean get() = feminine.isEmpty() && masculine.isEmpty()

    public companion object {
        public val NONE: NameSample = NameSample(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Draws a few names from a tradition at random. Left to itself a model reaches for the same few names
 * every time; a fresh handful of real ones to choose from is what spreads them out.
 */
public interface SampleNames {
    /**
     * Up to [FIRST] first names of each gender and [FAMILY] family names from [tradition], none of them a
     * word of a name in [taken], in random order. [NameSample.NONE] for a tradition with no names.
     */
    public operator fun invoke(tradition: NameTradition, taken: Collection<String> = emptyList()): NameSample

    public companion object {
        public const val FIRST: Int = 10
        public const val FAMILY: Int = 12
    }
}

@ContributesBinding(AppScope::class)
public class DefaultSampleNames internal constructor(private val random: Random) : SampleNames {

    @Inject
    public constructor() : this(Random.Default)

    override fun invoke(tradition: NameTradition, taken: Collection<String>): NameSample {
        val used = taken.flatMapTo(HashSet(), WornNameList::words)

        fun List<String>.draw(count: Int): List<String> =
            filter { name -> WornNameList.words(name).none(used::contains) }.shuffled(random).take(count)

        return NameSample(
            feminine = tradition.feminine.draw(SampleNames.FIRST),
            masculine = tradition.masculine.draw(SampleNames.FIRST),
            family = tradition.family.draw(SampleNames.FAMILY),
        )
    }
}
