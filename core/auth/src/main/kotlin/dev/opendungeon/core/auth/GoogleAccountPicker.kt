package dev.opendungeon.core.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.ClearCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import dev.opendungeon.core.model.AccountCredential
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/**
 * The player's Google account, through Credential Manager. The credential is the account's Google ID token, which the
 * Firebase cloud account signs in with. Every account on the phone is offered, not only those that signed in before,
 * since the first sign-in has none.
 */
@Inject
@ContributesBinding(AppScope::class)
public class GoogleAccountPicker(private val context: Context) : AccountPicker {

    override suspend fun pick(activity: Context): AccountPick {
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) return AccountPick.NotSetUp
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (_: GetCredentialCancellationException) {
            return AccountPick.Cancelled
        } catch (_: NoCredentialException) {
            return AccountPick.NoAccount
        } catch (e: GetCredentialException) {
            return AccountPick.Failed(e)
        }
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return AccountPick.Failed(IllegalStateException("Not a Google ID token: ${credential.type}"))
        }
        return try {
            AccountPick.Picked(AccountCredential(GoogleIdTokenCredential.createFrom(credential.data).idToken))
        } catch (e: GoogleIdTokenParsingException) {
            AccountPick.Failed(e)
        }
    }

    override suspend fun forget() {
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: ClearCredentialException) {
            // Nothing was remembered, or the system cannot say: either way the next sign-in still works.
        }
    }
}
