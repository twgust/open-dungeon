package dev.opendungeon.core.credentials

import dev.opendungeon.core.model.ApiKey
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import kotlinx.coroutines.flow.Flow

/**
 * Persists the player's OpenRouter key on this device. Implementations must encrypt it at rest.
 *
 * Failing to store or remove the key is expected, if rare, and comes back as [DataError.KeyStorage]; nothing here
 * throws it. How the key is kept, and what that can fail with, is the implementation's alone.
 */
public interface ApiKeyStore {
    /** The stored key, or `null` when none is stored or it cannot be read. Emits again whenever it changes. */
    public val apiKey: Flow<ApiKey?>

    /** Stores [apiKey] in place of any stored key. A key that cannot be stored safely is not stored at all. */
    public suspend fun write(apiKey: ApiKey): Outcome<Unit, DataError.KeyStorage>

    public suspend fun clear(): Outcome<Unit, DataError.KeyStorage>
}
