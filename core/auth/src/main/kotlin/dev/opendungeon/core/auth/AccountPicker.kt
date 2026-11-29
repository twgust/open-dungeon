package dev.opendungeon.core.auth

import android.content.Context
import dev.opendungeon.core.model.AccountCredential

/**
 * Asks the system which account the player keeps their stories under, and gives the credential the cloud account
 * signs in with. The picker and the cloud account are a pair: the credential is opaque to everything between them,
 * so how the player signs in can change behind this interface without a screen noticing.
 */
public interface AccountPicker {
    /** Asks from [activity], which the system's picker shows over: it must be an activity's context. */
    public suspend fun pick(activity: Context): AccountPick

    /** Lets the system forget the account was picked, so the next [pick] asks again. Never fails. */
    public suspend fun forget()
}

/** What asking for the player's account came to. */
public sealed interface AccountPick {
    public data class Picked(val credential: AccountCredential) : AccountPick

    /** The player closed the picker. */
    public data object Cancelled : AccountPick

    /** The phone has no account to offer. */
    public data object NoAccount : AccountPick

    /** This build cannot ask: it was built without what the picker needs. */
    public data object NotSetUp : AccountPick

    /** The system could not ask, or answered with something else; [cause] is kept for diagnosis, never shown. */
    public data class Failed(val cause: Throwable) : AccountPick
}
