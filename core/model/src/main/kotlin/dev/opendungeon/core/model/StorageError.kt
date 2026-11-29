package dev.opendungeon.core.model

/**
 * Why the device could not read or write what it keeps: drafts, stories, ledgers, the model setup, sync marks. Each case
 * maps to something the UI can say. Repositories fold their database's own failures into it, so nothing above them
 * knows which database it is.
 */
public sealed interface StorageError {
    /** The device has no space left. */
    public data object Full : StorageError

    /** The database failed for any other reason. [cause] is kept for diagnosis, never shown. */
    public data class Failed(val cause: Exception) : StorageError
}
