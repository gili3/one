package app.jarrabt.user

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.ProfilePhoto
import app.jarrabt.data.ProfileRepository
import app.jarrabt.data.ProfileStats
import app.jarrabt.data.profilePhotos
import app.jarrabt.data.rejectedCount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProfileUi(
    val loading: Boolean = true,
    @StringRes val error: Int? = null,
    /** Null until the first successful load, so the page shows «–» rather than a false zero. */
    val stats: ProfileStats? = null,
    val photos: List<ProfilePhoto> = emptyList(),
    /** Rejected experiences among the latest loaded: a hint that «تجاربي» has something to read (not a total). */
    val rejected: Int = 0,
    val avatarBusy: Boolean = false,
    @StringRes val avatarError: Int? = null,
)

/** Design page 7 «حسابي»: the numbers and photo grid, read from the user's own Firestore data. Reloaded on every visit of the tab. */
class ProfileViewModel(
    private val uid: String,
    private val repo: ProfileRepository = ProfileRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(ProfileUi())
    val ui: StateFlow<ProfileUi> = _ui.asStateFlow()

    fun load() {
        viewModelScope.launch {
            // A revisit keeps the numbers on screen while they refresh.
            _ui.update { it.copy(loading = it.stats == null, error = null) }
            try {
                coroutineScope {
                    val stats = async { repo.stats(uid) }
                    val recent = async { repo.recentExperiences(uid) }
                    val s = stats.await()
                    val list = recent.await()
                    val photos = profilePhotos(list)
                    _ui.update { it.copy(loading = false, stats = s, photos = photos, rejected = rejectedCount(list)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("profile.load", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    /** Crops, uploads and saves the picked picture; [onDone] gets the new URL so the screen can show it at once. */
    fun changeAvatar(context: Context, uri: Uri?, onDone: (String) -> Unit) {
        if (uri == null || _ui.value.avatarBusy) return
        val app = context.applicationContext
        viewModelScope.launch {
            _ui.update { it.copy(avatarBusy = true, avatarError = null) }
            try {
                val bytes = withContext(Dispatchers.IO) { ImageUtils.compressSquare(app, uri) }
                val url = repo.uploadAvatar(uid, bytes)
                _ui.update { it.copy(avatarBusy = false) }
                onDone(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(avatarBusy = false, avatarError = R.string.prof_avatar_error) }
            }
        }
    }
}
