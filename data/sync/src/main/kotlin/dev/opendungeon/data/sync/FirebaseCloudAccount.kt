package dev.opendungeon.data.sync

import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import dev.opendungeon.core.auth.AccountPicker
import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.sync.CloudAccount
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncError
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await

/**
 * Firebase Auth, signed in with the player's Google account: the account is who the stories in the cloud belong to.
 * Pairs with [AccountPicker]'s Google implementation, whose credential is the account's Google ID token.
 */
@Inject
@ContributesBinding(AppScope::class)
public class FirebaseCloudAccount(private val cloud: FirebaseCloud, private val picker: AccountPicker) : CloudAccount {

    override val configured: Boolean get() = cloud.configured

    private val auth: FirebaseAuth? get() = cloud.app?.let(FirebaseAuth::getInstance)

    override val user: Flow<CloudUser?>
        get() {
            val auth = auth ?: return flowOf(null)
            return callbackFlow {
                val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.toCloudUser()) }
                auth.addAuthStateListener(listener)
                awaitClose { auth.removeAuthStateListener(listener) }
            }.distinctUntilChanged()
        }

    override suspend fun signIn(credential: AccountCredential): Outcome<CloudUser, SyncError> {
        val auth = auth ?: return Outcome.Failure(SyncError.NotSetUp)
        return try {
            val result = auth.signInWithCredential(GoogleAuthProvider.getCredential(credential.value, null)).await()
            result.user?.toCloudUser()?.let { Outcome.Success(it) }
                ?: Outcome.Failure(SyncError.Cloud(IllegalStateException("Signed in with no user")))
        } catch (e: FirebaseException) {
            Outcome.Failure(SyncError.Cloud(e))
        }
    }

    override suspend fun signOut() {
        auth?.signOut()
        picker.forget()
    }

    private fun FirebaseUser.toCloudUser() = CloudUser(uid, email)
}
