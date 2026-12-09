package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.AuthorProfile
import app.jarrabt.data.Experience
import app.jarrabt.data.ProfileRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthorProfileUi(
    val loading: Boolean = true,
    /** The account document does not exist (deleted account): shown as «لا يوجد هذا الحساب». */
    val notFound: Boolean = false,
    val profile: AuthorProfile? = null,
    val publishedCount: Int? = null,
    val items: List<Experience> = emptyList(),
    val endReached: Boolean = false,
    val loadingMore: Boolean = false,
    @StringRes val error: Int? = null,
)

/** Batch 6: another user's public profile. Reads public fields only; the list is that user's approved experiences, newest first. */
class AuthorProfileViewModel(
    private val authorId: String,
    private val repo: ProfileRepository = ProfileRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(AuthorProfileUi())
    val ui: StateFlow<AuthorProfileUi> = _ui.asStateFlow()
    private var cursor: DocumentSnapshot? = null
    private var job: Job? = null

    init { load() }

    fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, notFound = false) }
            try {
                coroutineScope {
                    val profile = async { repo.authorProfile(authorId) }
                    val count = async { runCatching { repo.authorPublishedCount(authorId) }.getOrNull() } // a missing count never hides the profile
                    val page = async { repo.authorExperiencesPage(authorId, null) }
                    val p = profile.await()
                    val first = page.await()
                    cursor = first.cursor
                    _ui.update { it.copy(loading = false, notFound = p == null, profile = p, publishedCount = count.await(), items = first.items, endReached = first.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("author.load", e)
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
                val page = repo.authorExperiencesPage(authorId, cursor)
                cursor = page.cursor ?: cursor
                _ui.update { st -> st.copy(items = (st.items + page.items).distinctBy { it.id }, loadingMore = false, endReached = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("author.more", e)
                _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
            }
        }
    }
}
