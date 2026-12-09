package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.ProfileRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MyExperiencesUi(
    val items: List<Experience> = emptyList(),
    /** First page in flight (the list stays on screen while a revisit refreshes it). */
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    @StringRes val error: Int? = null,
    /** Document id being deleted: its buttons are disabled meanwhile. */
    val deletingId: String? = null,
    @StringRes val actionError: Int? = null,
)

/** «تجاربي»: the author's experiences with their state and the reviewer's reason; edit opens the form, delete removes the experience. */
class MyExperiencesViewModel(
    private val uid: String,
    private val profile: ProfileRepository = ProfileRepository(),
    private val experiences: ExperiencesRepository = ExperiencesRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(MyExperiencesUi())
    val ui: StateFlow<MyExperiencesUi> = _ui.asStateFlow()

    private var cursor: DocumentSnapshot? = null
    private var job: Job? = null

    /** Reloads from the first page; the previous list stays visible until the new one arrives. */
    fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(loading = true, loadingMore = false, error = null, actionError = null) }
            try {
                val page = profile.myExperiencesPage(uid, null)
                cursor = page.cursor
                _ui.update { it.copy(items = page.items, loading = false, endReached = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("myexp.load", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.endReached || cursor == null) return
        job = viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, error = null) }
            try {
                val page = profile.myExperiencesPage(uid, cursor)
                cursor = page.cursor ?: cursor
                _ui.update { st -> st.copy(items = (st.items + page.items).distinctBy { it.id }, loadingMore = false, endReached = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("myexp.load", e)
                _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
            }
        }
    }

    fun delete(e: Experience) {
        if (_ui.value.deletingId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(deletingId = e.id, actionError = null) }
            try {
                experiences.delete(uid, e.placeId)
                _ui.update { st -> st.copy(items = st.items.filter { it.id != e.id }, deletingId = null) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                ErrorReason.record("myexp.delete", ex)
                _ui.update { it.copy(deletingId = null, actionError = R.string.myexp_delete_error) }
            }
        }
    }
}
