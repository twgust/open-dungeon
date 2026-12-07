package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.drafting.DraftingError

/** Why work on a chronicle stopped short: a model that could not write it, or storage that could not keep it. */
public sealed interface ChronicleError {
    public data class Drafting(val error: DraftingError) : ChronicleError

    public data class Storage(val error: StorageError) : ChronicleError
}
