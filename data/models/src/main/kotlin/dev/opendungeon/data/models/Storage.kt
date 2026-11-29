package dev.opendungeon.data.models

import dev.opendungeon.core.database.roomStorage
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.mapError

/** Runs database work as [roomStorage] does, its failures said as [DataError.Storage]. */
internal inline fun <T> storage(block: () -> T): Outcome<T, DataError> = roomStorage(block).mapError(DataError::Storage)
