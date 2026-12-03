package app.jarrabt.admin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.DashboardCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUi(
    /** Missing key = not loaded yet or failed (shown as a dash, never as zero). */
    val counts: Map<DashboardCard, Int> = emptyMap(),
    val failed: Set<DashboardCard> = emptySet(),
    val activity: List<AuditEntry> = emptyList(),
    val activityFailed: Boolean = false,
    val loading: Boolean = true,
)

class DashboardViewModel(private val repo: DashboardRepository) : ViewModel() {
    constructor() : this(DashboardRepository())

    private val _ui = MutableStateFlow(DashboardUi())
    val ui: StateFlow<DashboardUi> = _ui.asStateFlow()
    private var job: Job? = null

    /** Each counter loads on its own, so one denied or failing query never blanks the others. */
    fun load(cards: List<DashboardCard>, withActivity: Boolean) {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(loading = true) }
            val now = System.currentTimeMillis()
            coroutineScope {
                val counts = cards.map { card ->
                    async {
                        try {
                            card to repo.count(card, now)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            card to null
                        }
                    }
                }
                val activity = async {
                    if (!withActivity) return@async emptyList<AuditEntry>() to false
                    try {
                        repo.recentActivity() to false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        emptyList<AuditEntry>() to true
                    }
                }
                val results = counts.awaitAll()
                val (entries, activityFailed) = activity.await()
                _ui.update {
                    it.copy(
                        counts = results.mapNotNull { (c, n) -> n?.let { c to it } }.toMap(),
                        failed = results.filter { it.second == null }.map { it.first }.toSet(),
                        activity = entries, activityFailed = activityFailed, loading = false,
                    )
                }
            }
        }
    }
}
