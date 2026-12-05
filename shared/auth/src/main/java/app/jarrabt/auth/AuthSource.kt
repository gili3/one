package app.jarrabt.auth

import android.content.Context
import kotlinx.coroutines.flow.StateFlow

/** What [AuthViewModel] needs from the data layer; the seam that lets tests use a fake instead of Firebase (D14). */
interface AuthSource {
    val state: StateFlow<AuthState>
    suspend fun signInEmail(email: String, password: String)
    suspend fun signUpEmail(name: String, email: String, password: String)
    suspend fun signInGoogle(context: Context)
    suspend fun signInGuest()
    suspend fun sendReset(email: String)
    suspend fun resendVerification()
    suspend fun refresh()
    fun signOut()
    suspend fun deleteAccount()
    suspend fun loadProfile(uid: String): Profile
    suspend fun saveProfile(uid: String, name: String, bio: String)
}
