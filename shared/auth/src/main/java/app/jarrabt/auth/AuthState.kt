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

data class Profile(val displayName: String, val bio: String)
