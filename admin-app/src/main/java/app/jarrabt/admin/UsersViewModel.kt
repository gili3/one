package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.UserCursor
import app.jarrabt.data.UserDetail
import app.jarrabt.data.UserFilter
import app.jarrabt.data.UserRow
import app.jarrabt.data.applyBanToList
import app.jarrabt.data.canBanUser
import app.jarrabt.data.looksLikeEmail
import app.jarrabt.data.mergePage
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class UsersUi(
    val filter: UserFilter = UserFilter.ALL,
    /** The text in the search box. */
    val query: String = "",
    /** The e-mail whose single result is shown instead of the list; null while the list is shown. */
    val searchedEmail: String? = null,
    val invalidEmail: Boolean = false,
    val rows: List<UserRow> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    /** The account whose detail is open. */
    val opened: UserRow? = null,
    val detail: UserDetail? = null,
    val detailLoading: Boolean = false,
    val detailFailed: Boolean = false,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
)

/** T27: browse and search accounts, see what one wrote, ban or unban it (permission `users.ban`, enforced by the callables). */
class UsersViewModel(
    private val repo: UsersSource,
    private val currentUid: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid },
) : ViewModel() {
    constructor() : this(UsersRepository())

    private val _ui = MutableStateFlow(UsersUi())
    val ui: StateFlow<UsersUi> = _ui.asStateFlow()
    private var generation = 0 // late answers of a previous search, filter or reload are dropped
    private var cursor: UserCursor? = null
    private var detailGeneration = 0

    init { load() }

    fun setQuery(text: String) = _ui.update { it.copy(query = text.take(200), invalidEmail = false) }

    /** An empty box shows the list again; anything else must be a whole e-mail address (the server looks accounts up by it). */
    fun search() {
        val text = _ui.value.query.trim()
        if (text.isEmpty()) { showList(); return }
        if (!looksLikeEmail(text)) { _ui.update { it.copy(invalidEmail = true) }; return }
        _ui.update { it.copy(searchedEmail = text.lowercase(), invalidEmail = false) }
        load()
    }

    fun select(filter: UserFilter) {
        if (filter == _ui.value.filter && _ui.value.searchedEmail == null) return
        _ui.update { it.copy(filter = filter, query = "", searchedEmail = null, invalidEmail = false) }
        load()
    }

    private fun showList() {
        if (_ui.value.searchedEmail == null) return
        _ui.update { it.copy(searchedEmail = null, invalidEmail = false) }
        load()
    }

    /** Reloads from the first page. */
    fun load() {
        val gen = ++generation
        val s = _ui.value
        cursor = null
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, loadingMore = false, rows = emptyList(), endReached = false, error = null) }
            try {
                val page = repo.page(s.filter, s.searchedEmail)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(rows = page.rows, loading = false, endReached = page.cursor == null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.endReached || s.searchedEmail != null) return
        val after = cursor ?: return
        val gen = generation
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, error = null) }
            try {
                val page = repo.page(s.filter, null, after)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(rows = mergePage(it.rows, page.rows) { r -> r.uid }, loadingMore = false, endReached = page.cursor == null) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
            }
        }
    }

    /** Whether the ban button is offered for [row] (never for staff or oneself). */
    fun canBan(row: UserRow): Boolean = canBanUser(row, currentUid(), permitted = true)

    fun open(row: UserRow) {
        _ui.update { it.copy(opened = row, detail = null, detailFailed = false, error = null) }
        loadDetail(row.uid)
    }

    fun retryDetail() { _ui.value.opened?.let { loadDetail(it.uid) } }

    fun close() {
        detailGeneration++
        _ui.update { it.copy(opened = null, detail = null, detailLoading = false, detailFailed = false) }
    }

    private fun loadDetail(uid: String) {
        val gen = ++detailGeneration
        viewModelScope.launch {
            _ui.update { it.copy(detailLoading = true, detailFailed = false) }
            try {
                val detail = repo.detail(uid)
                if (gen == detailGeneration) _ui.update { it.copy(detail = detail, opened = detail.user, detailLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == detailGeneration) _ui.update { it.copy(detailLoading = false, detailFailed = true) }
            }
        }
    }

    /** A reason is required for a ban (it goes to the audit log); [hideContent] also hides what the account wrote. */
    fun ban(reason: String, hideContent: Boolean) {
        if (reason.isBlank()) return
        setBanned(true, reason.trim(), hideContent)
    }

    fun unban(reason: String) = setBanned(false, reason.trim(), false)

    private fun setBanned(banned: Boolean, reason: String, hideContent: Boolean) {
        val target = _ui.value.opened ?: return
        if (_ui.value.busy || !canBan(target)) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null) }
            try {
                repo.setBanned(target.uid, banned, reason, hideContent)
                _ui.update { s ->
                    s.copy(
                        busy = false,
                        rows = applyBanToList(s.rows, target.uid, banned, s.filter),
                        opened = target.copy(banned = banned, inconsistent = false),
                    )
                }
                loadDetail(target.uid) // the new entry in the history and the new counts
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = usersErrorFor(classifyCallable(e))) }
            }
        }
    }
}

/** The message a failed ban or unban shows (codes set in `banUser`, admin.ts). */
@StringRes
internal fun usersErrorFor(failure: CallableFailure): Int = when (failure) {
    CallableFailure.PRECONDITION -> R.string.err_ban_staff // the only precondition `banUser` raises: the target is staff
    CallableFailure.NOT_FOUND -> R.string.err_user_missing
    CallableFailure.GOOGLE_ONLY -> R.string.err_google_only
    CallableFailure.DENIED -> R.string.err_no_permission
    else -> R.string.err_save
}
