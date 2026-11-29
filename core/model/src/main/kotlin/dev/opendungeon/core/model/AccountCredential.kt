package dev.opendungeon.core.model

/**
 * Proof of the player's account, as the system's account picker gave it, for the cloud to sign in with.
 *
 * Opaque on purpose: only the cloud account paired with the picker reads it. Changing how the player signs in changes
 * those two implementations and nothing that passes the credential between them.
 */
@JvmInline
public value class AccountCredential(public val value: String) {
    /** A credential is a secret: never leak it into logs, crash reports or UI state dumps. */
    override fun toString(): String = "AccountCredential(…)"
}
