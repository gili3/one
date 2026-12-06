package app.jarrabt.auth

import android.content.Context
import android.util.Patterns
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUi(
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
    @StringRes val info: Int? = null,
)

class AuthViewModel(
    private val repo: AuthSource,
    /** Email format check; the default is Android's own, tests pass a plain one (`Patterns` is not available on the JVM). */
    private val isEmail: (String) -> Boolean = { Patterns.EMAIL_ADDRESS.matcher(it.trim()).matches() },
) : ViewModel() {
    constructor() : this(AuthRepository())

    val state: StateFlow<AuthState> = repo.state

    private val _ui = MutableStateFlow(AuthUi())
    val ui: StateFlow<AuthUi> = _ui.asStateFlow()

    private val _profile = MutableStateFlow<Profile?>(null)
    val profile: StateFlow<Profile?> = _profile.asStateFlow()

    fun clearMessages() { _ui.value = AuthUi() }

    private fun run(@StringRes successInfo: Int? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            _ui.value = AuthUi(busy = true)
            try {
                block()
                _ui.value = AuthUi(info = successInfo)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = AuthUi(error = mapError(e))
            }
        }
    }

    private fun validEmail(e: String) = isEmail(e)

    fun signIn(email: String, password: String) = run {
        if (email.isBlank() || password.isEmpty()) throw ValidationException(R.string.err_empty)
        if (!validEmail(email)) throw ValidationException(R.string.err_email)
        repo.signInEmail(email, password)
    }

    fun signUp(name: String, email: String, password: String) = run {
        if (name.isBlank() || email.isBlank() || password.isEmpty()) throw ValidationException(R.string.err_empty)
        if (name.trim().length > 50) throw ValidationException(R.string.err_name_len)
        if (!validEmail(email)) throw ValidationException(R.string.err_email)
        if (password.length < 6) throw ValidationException(R.string.err_weak)
        repo.signUpEmail(name, email, password)
    }

    fun guest() = run { repo.signInGuest() }

    fun google(context: Context) = run { repo.signInGoogle(context) }

    fun resetPassword(email: String) = run(R.string.info_reset_sent) {
        if (!validEmail(email)) throw ValidationException(R.string.err_email)
        repo.sendReset(email)
    }

    fun resendVerification() = run(R.string.info_resent) { repo.resendVerification() }

    fun checkVerified() = run {
        repo.refresh()
        if (repo.state.value is AuthState.NeedsVerification) throw ValidationException(R.string.err_not_verified_yet)
    }

    fun refreshClaims() = run { repo.refresh() }

    fun signOut() = repo.signOut()

    fun deleteAccount() = run { repo.deleteAccount() }

    fun loadProfile(uid: String) {
        viewModelScope.launch { runCatching { repo.loadProfile(uid) }.onSuccess { _profile.value = it } }
    }

    /** Shows a freshly uploaded avatar without another read of the profile document. */
    fun setPhotoUrl(url: String) { _profile.value = _profile.value?.copy(photoUrl = url) }

    fun saveProfile(uid: String, name: String, bio: String) = run(R.string.info_saved) {
        if (name.trim().isEmpty() || name.trim().length > 50) throw ValidationException(R.string.err_name_len)
        if (bio.trim().length > 300) throw ValidationException(R.string.err_bio_len)
        repo.saveProfile(uid, name, bio)
        _profile.value = _profile.value?.copy(displayName = name.trim(), bio = bio.trim()) ?: Profile(name.trim(), bio.trim())
    }
}
