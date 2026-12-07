package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError

/**
 * Runs [attempt] up to [times] times, until it says it is done: `true` once its edit is kept or nothing is left to
 * do, `false` when the chronicle changed meanwhile and it is worth deciding again on the story as it now stands.
 */
internal suspend inline fun retrying(
    times: Int,
    attempt: () -> Outcome<Boolean, StorageError>,
): Outcome<Unit, StorageError> {
    repeat(times) {
        when (val tried = attempt()) {
            is Outcome.Failure -> return tried
            is Outcome.Success -> if (tried.value) return Outcome.Success(Unit)
        }
    }
    return Outcome.Success(Unit)
}
