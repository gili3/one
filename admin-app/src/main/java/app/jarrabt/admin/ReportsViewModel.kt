package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.REPORT_NOTE_BANNED
import app.jarrabt.data.REPORT_NOTE_HIDDEN
import app.jarrabt.data.ReportFilter
import app.jarrabt.data.isReportOpen
import com.google.firebase.functions.FirebaseFunctionsException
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
    val busyId: String? = null,
    @StringRes val error: Int? = null,
    @StringRes val info: Int? = null,
)

class ReportsViewModel(private val repo: ModerationRepository) : ViewModel() {
    constructor() : this(ModerationRepository())

    private val _ui = MutableStateFlow(ReportsUi())
    val ui: StateFlow<ReportsUi> = _ui.asStateFlow()

    init { load() }

    fun select(filter: ReportFilter) {
        if (filter == _ui.value.filter) return
        _ui.update { it.copy(filter = filter, items = emptyList()) }
        load()
    }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, info = null) }
            try {
                val reports = repo.reports(_ui.value.filter)
                val items = coroutineScope { reports.map { r -> async { ReportItem(r, repo.target(r.targetType, r.targetId)) } }.awaitAll() }
                _ui.update { it.copy(items = items, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    private fun run(item: ReportItem, status: String, note: String, block: suspend () -> Unit) {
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
                        else s.items.map { if (it.report.id == item.report.id) it.copy(report = it.report.copy(status = status, note = note)) else it },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val denied = e is FirebaseFunctionsException && e.code == FirebaseFunctionsException.Code.PERMISSION_DENIED
                _ui.update { it.copy(busyId = null, error = if (denied) R.string.err_no_permission else R.string.err_save) }
            }
        }
    }

    fun close(item: ReportItem, status: String) = run(item, status, "") { repo.resolve(item.report.id, status, "") }

    /** Hide the content, then close the report as resolved. */
    fun hideAndResolve(item: ReportItem) = run(item, "resolved", REPORT_NOTE_HIDDEN) {
        repo.hideTarget(item.report.targetType, item.report.targetId, item.report.reason)
        repo.resolve(item.report.id, "resolved", REPORT_NOTE_HIDDEN)
    }

    /** Ban the author of the reported content, then close the report as resolved. */
    fun banAndResolve(item: ReportItem) = run(item, "resolved", REPORT_NOTE_BANNED) {
        val uid = item.target?.authorId ?: throw IllegalStateException("no author")
        repo.setBanned(uid, true, "report ${item.report.id}: ${item.report.reason}")
        repo.resolve(item.report.id, "resolved", REPORT_NOTE_BANNED)
    }
}
