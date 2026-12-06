package app.jarrabt.user

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.NoticeCategory
import app.jarrabt.data.NotificationPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long sign-out waits for this device to be released; offline writes would otherwise wait forever. */
internal const val RELEASE_TIMEOUT_MS = 4_000L

data class NotificationSettingsUi(
    val prefs: NotificationPrefs = NotificationPrefs(),
    val loading: Boolean = true,
    /** The switches are shown only once the saved values were read: a guessed position could overwrite the real ones on the next save. */
    val loaded: Boolean = false,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
)

/** The three notification switches of «الإعدادات»: reads the saved values, saves each change at once and reverts it when saving fails. */
class NotificationSettingsViewModel(
    private val uid: String,
    private val source: NoticeSettingsSource,
) : ViewModel() {
    constructor(uid: String, context: Context) : this(uid, NotificationSync(context))

    private val _ui = MutableStateFlow(NotificationSettingsUi())
    val ui: StateFlow<NotificationSettingsUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val prefs = source.load(uid)
                _ui.update { it.copy(prefs = prefs, loading = false, loaded = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun set(category: NoticeCategory, on: Boolean) {
        val before = _ui.value
        if (!before.loaded || before.busy) return
        val next = before.prefs.withCategory(category, on)
        if (next == before.prefs) return
        _ui.update { it.copy(prefs = next, busy = true, error = null) }
        viewModelScope.launch {
            try {
                source.save(uid, next)
                _ui.update { it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(prefs = before.prefs, busy = false, error = R.string.notif_save_error) }
                return@launch
            }
            if (category == NoticeCategory.EVENTS) {
                // The topics follow the switch; if this fails the next app start repeats it, so it is not shown as an error.
                try { source.applyTopics(next) } catch (e: CancellationException) { throw e } catch (e: Exception) { }
            }
        }
    }

    /** Releases this device (best effort, bounded in time) and then runs [signOut], so a signed-out device stops receiving the account's notices. */
    fun releaseThen(signOut: () -> Unit) {
        viewModelScope.launch {
            try {
                withTimeoutOrNull(RELEASE_TIMEOUT_MS) { source.release(uid) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) { }
            signOut()
        }
    }
}
