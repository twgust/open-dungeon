package dev.opendungeon.domain.drafting.ensemble

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlin.random.Random

/** Where a turn told by the cast gets its randomness: who moves, in what order, and how attempts go. */
public fun interface Chance {
    /** A number from 0 up to, not including, [bound]. */
    public fun below(bound: Int): Int
}

/** Chance as the platform's random numbers give it. */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultChance : Chance {
    override fun below(bound: Int): Int = Random.nextInt(bound)
}

/** True [percent] times in a hundred. */
internal fun Chance.percent(percent: Int): Boolean = below(EnsembleRules.PERCENT) < percent

/** One of [items], each as likely. */
internal fun <T> Chance.pick(items: List<T>): T = items[below(items.size)]

/** [items] in an order of chance's choosing, each order as likely. */
internal fun <T> Chance.shuffled(items: List<T>): List<T> {
    val list = items.toMutableList()
    for (last in list.lastIndex downTo 1) {
        val other = below(last + 1)
        list[last] = list[other].also { list[other] = list[last] }
    }
    return list
}
