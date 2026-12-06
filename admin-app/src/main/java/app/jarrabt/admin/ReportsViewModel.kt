package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.REPORT_NOTE_BANNED
import app.jarrabt.data.REPORT_NOTE_HIDDEN
import app.jarrabt.data.ReportFilter
import app.jarrabt.data.isReportOpen
import app.jarrabt.data.mergePage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReportItem(val report: Report, val target: ReportTarget?)

data class ReportsUi(
    val filter: ReportFilter = ReportFilter.OPEN,
    val items: List<ReportItem> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    /** True once the last page was loaded (nothing more to fetch). */
    val endReached: Boolean = false,
    val busyId: String? = null,
    @StringRes val error: Int? = null,
    @StringRes val info: Int? = null,
)

class ReportsViewModel(
    private val repo: ReportsSource,
    private val currentUid: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid },
) : ViewModel() {
    constructor() : this(ModerationRepository())

    private val _ui = MutableStateFlow(ReportsUi())
    val ui: StateFlow<ReportsUi> = _ui.asStateFlow()
    private var generation = 0 // late answers of a previous filter or reload are dropped
    private var cursor: DocumentSnapshot? = null

    /** Uid of the signed-in moderator; a report in review by someone else is locked for this user. */
    val myUid: String? get() = currentUid()

    init { load() }

    fun select(filter: ReportFilter) {
        if (filter == _ui.value.filter) return
        _ui.update { it.copy(filter = filter, items = emptyList(), endReached = false) }
        load()
    }

    /** Reloads the first page (open reports show the oldest first). */
    fun load() {
        val gen = ++generation
        cursor = null
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, loadingMore = false, error = null, info = null) }
            try {
                val page = repo.reports(_ui.value.filter)
                val items = withTargets(page.reports)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(items = items, loading = false, endReached = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    /** Appends the next page of the current filter. */
    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.endReached) return
        val after = cursor ?: return
        val gen = generation
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, error = null) }
            try {
                val page = repo.reports(s.filter, after)
                val items = withTargets(page.reports)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(items = mergePage(it.items, items) { i -> i.report.id }, loadingMore = false, endReached = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
            }
        }
    }

    private suspend fun withTargets(reports: List<Report>): List<ReportItem> =
        coroutineScope { reports.map { r -> async { ReportItem(r, repo.target(r.targetType, r.targetId)) } }.awaitAll() }

    private fun run(item: ReportItem, status: String, note: String, handledBy: String = myUid.orEmpty(), block: suspend () -> Unit) {
        if (_ui.value.busyId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busyId = item.report.id, error = null, info = null) }
            try {
                block()
                _ui.update { s ->
                    s.copy(
                        busyId = null, info = R.string.rep_done,
                        // In «مفتوحة» a handled report leaves the list; in «تمت المعالجة»/«الكل» it stays, now showing its outcome.
                        items = if (s.filter == ReportFilter.OPEN && !isReportOpen(status)) s.items.filterNot { it.report.id == item.report.id }
                        else s.items.map { if (it.report.id == item.report.id) it.copy(report = it.report.copy(status = status, note = note, handledBy = handledBy)) else it },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val failure = classifyCallable(e)
                val blocked = failure == CallableFailure.REPORT_CLAIMED || failure == CallableFailure.REPORT_HANDLED ||
                    failure == CallableFailure.REPORT_NOT_IN_REVIEW || failure == CallableFailure.PRECONDITION
                val msg = when (failure) {
                    CallableFailure.REPORT_CLAIMED -> R.string.err_report_claimed
                    CallableFailure.REPORT_HANDLED -> R.string.err_report_handled
                    CallableFailure.REPORT_NOT_IN_REVIEW -> R.string.err_report_not_in_review
                    CallableFailure.GOOGLE_ONLY -> R.string.err_google_only
                    CallableFailure.DENIED -> R.string.err_no_permission
                    else -> R.string.err_save
                }
                _ui.update { it.copy(busyId = null, error = msg) }
                // Someone else changed the report meanwhile: show its real state.
                if (blocked) load()
            }
        }
    }

    fun close(item: ReportItem, status: String) = run(item, status, "") { repo.resolve(item.report.id, status, "") }

    /** «استلام البلاغ»: the report moves to review under this moderator; others can no longer decide it. */
    fun claim(item: ReportItem) = run(item, "in_review", "") { repo.resolve(item.report.id, "in_review", "") }

    /** T08 «إلغاء الاستلام»: the report goes back to the queue and any moderator can take it. */
    fun release(item: ReportItem) = run(item, "new", "", handledBy = "") { repo.release(item.report.id) }

    /** Hide the content, then close the report as resolved. */
    fun hideAndResolve(item: ReportItem) = run(item, "resolved", REPORT_NOTE_HIDDEN) {
        repo.resolve(item.report.id, "in_review", "") // refused when another moderator holds it, before anything is hidden
        repo.hideTarget(item.report.targetType, item.report.targetId, item.report.reason, item.target)
        repo.resolve(item.report.id, "resolved", REPORT_NOTE_HIDDEN)
    }

    /** Ban the author of the reported content, then close the report as resolved. */
    fun banAndResolve(item: ReportItem, hideContent: Boolean = false) = run(item, "resolved", REPORT_NOTE_BANNED) {
        val uid = item.target?.authorId ?: throw IllegalStateException("no author")
        repo.resolve(item.report.id, "in_review", "") // refused when another moderator holds it, before the ban
        repo.setBanned(uid, true, "report ${item.report.id}: ${item.report.reason}", hideContent)
        repo.resolve(item.report.id, "resolved", REPORT_NOTE_BANNED)
    }
}
