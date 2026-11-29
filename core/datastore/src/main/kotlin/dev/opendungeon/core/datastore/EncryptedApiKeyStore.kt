package dev.opendungeon.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.opendungeon.core.credentials.ApiKeyStore
import dev.opendungeon.core.model.ApiKey
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * Keeps the OpenRouter key in a dedicated Preferences DataStore, encrypted with a Keystore key.
 * The key never leaves the device: it is deliberately not synced to Firebase.
 *
 * Singleton because DataStore allows only one instance per file.
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class EncryptedApiKeyStore(context: Context) : ApiKeyStore {

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create {
        context.preferencesDataStoreFile(FILE_NAME)
    }
    private val cipher = KeystoreCipher(KEYSTORE_ALIAS)

    /** A file that cannot be read reads as no key, as DataStore advises: the player can connect again. */
    override val apiKey: Flow<ApiKey?> = dataStore.data
        .catch { cause -> if (cause is IOException) emit(emptyPreferences()) else throw cause }
        .map { prefs -> prefs[ENCRYPTED_KEY]?.let(cipher::decryptOrNull)?.let(ApiKey::parse) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    override suspend fun write(apiKey: ApiKey): Outcome<Unit, DataError.KeyStorage> {
        val encrypted = try {
            withContext(Dispatchers.IO) { cipher.encrypt(apiKey.value) }
        } catch (_: GeneralSecurityException) {
            // The Keystore refused: the key cannot be stored safely, so it is not stored at all.
            return Outcome.Failure(DataError.KeyStorage)
        }
        return edited { it[ENCRYPTED_KEY] = encrypted }
    }

    override suspend fun clear(): Outcome<Unit, DataError.KeyStorage> = edited { it.remove(ENCRYPTED_KEY) }

    /** Applies [change] to the file; a file the device cannot write fails it. */
    private suspend fun edited(change: (MutablePreferences) -> Unit): Outcome<Unit, DataError.KeyStorage> = try {
        dataStore.edit(change)
        Outcome.Success(Unit)
    } catch (_: IOException) {
        Outcome.Failure(DataError.KeyStorage)
    }

    private companion object {
        const val FILE_NAME = "openrouter_credentials"
        const val KEYSTORE_ALIAS = "opendungeon.openrouter.api_key"
        val ENCRYPTED_KEY = stringPreferencesKey("api_key")
    }
}
