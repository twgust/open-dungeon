package dev.opendungeon.core.database

import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteFullException
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

/**
 * Runs database calls and folds SQLite's failures into a [StorageError], so no repository lets one through. Only
 * SQLite's own exceptions are caught: anything else Room throws, such as a missing migration, is a bug.
 */
public inline fun <T> roomStorage(block: () -> T): Outcome<T, StorageError> = try {
    Outcome.Success(block())
} catch (_: SQLiteFullException) {
    Outcome.Failure(StorageError.Full)
} catch (e: SQLiteException) {
    Outcome.Failure(StorageError.Failed(e))
}

/**
 * [this] flow, ending with [unreadable] when the database cannot be read, rather than failing whoever follows it.
 * Anything else that fails it is a bug, and still fails it.
 */
public fun <T> Flow<T>.orWhenUnreadable(unreadable: T): Flow<T> =
    catch { cause -> if (cause is SQLiteException) emit(unreadable) else throw cause }
