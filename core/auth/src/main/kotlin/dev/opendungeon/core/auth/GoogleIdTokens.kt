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

/** What asking for the player's Google account came to. */
public sealed interface GoogleIdToken {
    public data class Given(val token: String) : GoogleIdToken

    /** The player closed the account picker. */
    public data object Cancelled : GoogleIdToken

    /** The phone has no Google account to offer. */
    public data object NoAccount : GoogleIdToken

    /** This build has no web client ID to ask with. */
    public data object NotSetUp : GoogleIdToken

    /** The system could not ask, or answered with something else; [cause] is kept for diagnosis, never shown. */
    public data class Failed(val cause: Throwable) : GoogleIdToken
}

/**
 * Asks the system's account picker for the player's Google account and gives its ID token, for the cloud to sign in
 * with. Every account on the phone is offered, not only those that signed in before, since the first sign-in has none.
 */
public object GoogleIdTokens {
    public val configured: Boolean get() = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank()

    /** Asks from [activity], which the picker shows over: it must be an activity's context. */
    public suspend fun request(activity: Context): GoogleIdToken {
        if (!configured) return GoogleIdToken.NotSetUp
        val option = GetGoogleIdOption.Builder()
            .setServerClientId(BuildConfig.GOOGLE_WEB_CLIENT_ID)
            .setFilterByAuthorizedAccounts(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val credential = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (_: GetCredentialCancellationException) {
            return GoogleIdToken.Cancelled
        } catch (_: NoCredentialException) {
            return GoogleIdToken.NoAccount
        } catch (e: GetCredentialException) {
            return GoogleIdToken.Failed(e)
        }
        if (credential !is CustomCredential ||
            credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            return GoogleIdToken.Failed(IllegalStateException("Not a Google ID token: ${credential.type}"))
        }
        return try {
            GoogleIdToken.Given(GoogleIdTokenCredential.createFrom(credential.data).idToken)
        } catch (e: GoogleIdTokenParsingException) {
            GoogleIdToken.Failed(e)
        }
    }

    /** Lets the system forget the account was chosen, so the next sign-in asks again. */
    public suspend fun forget(context: Context) {
        try {
            CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
        } catch (_: ClearCredentialException) {
            // Nothing was remembered, or the system cannot say: either way the next sign-in still works.
        }
    }
}
