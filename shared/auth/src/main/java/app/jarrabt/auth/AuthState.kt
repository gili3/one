package app.jarrabt.auth

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class NeedsVerification(val email: String) : AuthState
    data class SignedIn(
        val uid: String,
        val email: String?,
        val displayName: String,
        val isAdmin: Boolean,
        val isSuperAdmin: Boolean,
        val role: String?,
        val perms: List<String>,
        val isGuest: Boolean = false,
    ) : AuthState
}

/** [photoUrl] is the Google picture at sign-up, or the one the user later uploaded; empty when there is none. */
data class Profile(val displayName: String, val bio: String, val photoUrl: String = "")
