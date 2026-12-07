package dev.opendungeon.feature.play.domain

import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [work], which hands its expected failures back typed. A throw is therefore a bug: it ends [work] and goes to
 * [onBug], to be shown and reported, instead of ending the scope [work] runs in and the app with it.
 */
@Suppress("TooGenericExceptionCaught")
internal suspend inline fun reportingBugs(onBug: suspend (Exception) -> Unit, work: () -> Unit) {
    try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onBug(e)
    }
}
