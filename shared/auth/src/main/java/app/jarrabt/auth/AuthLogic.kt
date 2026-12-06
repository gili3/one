package app.jarrabt.auth

import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException

internal const val DEFAULT_NAME = "مستخدم"
internal const val GUEST_NAME = "ضيف"
private const val MAX_NAME = 50

/** How the signed-in Firebase user is treated; decides what [AuthRepository] publishes. */
internal enum class UserKind { GUEST, NEEDS_VERIFICATION, VERIFIED }

/** Guests browse only. A password account must confirm its e-mail first; Google (and any other provider) accounts are verified already. */
internal fun userKind(isAnonymous: Boolean, usesPassword: Boolean, emailVerified: Boolean): UserKind = when {
    isAnonymous -> UserKind.GUEST
    usesPassword && !emailVerified -> UserKind.NEEDS_VERIFICATION
    else -> UserKind.VERIFIED
}

/** The staff part of the ID token, read the way the server sets it (`admin`, `superAdmin`, `role`, `perms`). */
internal data class StaffClaims(val admin: Boolean, val superAdmin: Boolean, val role: String?, val perms: List<String>)

internal fun staffClaims(claims: Map<String, Any?>): StaffClaims {
    val admin = claims["admin"] == true
    return StaffClaims(
        admin = admin,
        superAdmin = admin && claims["superAdmin"] == true, // a super-admin flag without `admin` grants nothing
        role = claims["role"] as? String,
        perms = (claims["perms"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
    )
}

/** The name shown in the app: the profile name, else the e-mail's local part, else a generic one. */
internal fun shownName(displayName: String?, email: String?): String =
    displayName ?: email?.substringBefore('@') ?: DEFAULT_NAME

/** The name written to a new `users/{uid}` document: the sign-up name first, trimmed, at most 50 characters, never blank. */
internal fun newUserDocName(pendingName: String?, displayName: String?, email: String?): String =
    (pendingName ?: shownName(displayName, email)).trim().take(MAX_NAME).ifBlank { DEFAULT_NAME }

/**
 * Whether a failed token renewal means the session itself is dead (role removed or changed, account disabled or deleted)
 * and must end, rather than a passing problem such as no network, where the current session stays as it is (S-07 / P-01).
 */
internal fun endsSession(renewalFailure: Throwable?): Boolean =
    renewalFailure is FirebaseAuthInvalidUserException || renewalFailure is FirebaseAuthInvalidCredentialsException
