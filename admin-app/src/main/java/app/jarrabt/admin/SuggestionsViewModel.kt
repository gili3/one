package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.auth.FUNCTIONS_REGION
import app.jarrabt.data.AdminRepository
import app.jarrabt.data.PlaceSuggestion
import app.jarrabt.data.PlaceSuggestionsRepository
import app.jarrabt.data.SuggestionStatus
import app.jarrabt.data.Taxon
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** What the suggestions screen needs from the data layer (a seam so the ViewModel can be tested without Firebase). */
interface SuggestionsSource {
    suspend fun byStatus(status: String): List<PlaceSuggestion>

    /** decision: approved | rejected (a reason is required for rejected). Returns the id of the created place on approval. */
    suspend fun decide(id: String, decision: String, reason: String): String?

    /** Category / city names, display only. [collection] is `categories` or `cities`. */
    suspend fun taxa(collection: String): List<Taxon>
}

/** Staff review of user-suggested places. The decision goes through `reviewPlaceSuggestion` (permission + audit on the server). */
class SuggestionsRepository(
    private val reads: PlaceSuggestionsRepository,
    private val functions: FirebaseFunctions,
    private val admin: AdminRepository,
) : SuggestionsSource {
    constructor() : this(PlaceSuggestionsRepository(), FirebaseFunctions.getInstance(FUNCTIONS_REGION), AdminRepository())

    override suspend fun byStatus(status: String): List<PlaceSuggestion> = reads.byStatus(status)

    override suspend fun decide(id: String, decision: String, reason: String): String? {
        val result = functions.getHttpsCallable("reviewPlaceSuggestion")
            .call(mapOf("suggestionId" to id, "decision" to decision, "reason" to reason)).await()
        return (result.data as? Map<*, *>)?.get("placeId") as? String
    }

    override suspend fun taxa(collection: String): List<Taxon> = admin.allTaxa(collection)
}

/** Which suggestions the screen lists; the value is the Firestore `status`. */
enum class SuggestionFilter(val status: String) {
    PENDING(SuggestionStatus.PENDING), APPROVED(SuggestionStatus.APPROVED), REJECTED(SuggestionStatus.REJECTED),
}

data class SuggestionsUi(
    val filter: SuggestionFilter = SuggestionFilter.PENDING,
    val items: List<PlaceSuggestion> = emptyList(),
    val categoryNames: Map<String, String> = emptyMap(),
    val cityNames: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val busyId: String? = null,
    /** Set after an approval so the places list can refresh. */
    val approvedCount: Int = 0,
    @StringRes val error: Int? = null,
)

class SuggestionsViewModel(
    private val repo: SuggestionsSource,
) : ViewModel() {
    constructor() : this(SuggestionsRepository())

    private val _ui = MutableStateFlow(SuggestionsUi())
    val ui: StateFlow<SuggestionsUi> = _ui.asStateFlow()
    private var generation = 0 // late answers of a previous filter are dropped

    init { load() }

    fun select(filter: SuggestionFilter) {
        if (filter == _ui.value.filter) return
        _ui.update { it.copy(filter = filter, items = emptyList()) }
        load()
    }

    fun load() {
        val gen = ++generation
        val status = _ui.value.filter.status
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val list = repo.byStatus(status)
                // Names are display-only; a failure here must not hide the queue.
                val cats = if (_ui.value.categoryNames.isEmpty()) runCatching { repo.taxa("categories") }.getOrNull() else null
                val cities = if (_ui.value.cityNames.isEmpty()) runCatching { repo.taxa("cities") }.getOrNull() else null
                if (gen == generation) _ui.update {
                    it.copy(
                        items = list, loading = false,
                        categoryNames = cats?.associate { t -> t.id to t.name } ?: it.categoryNames,
                        cityNames = cities?.associate { t -> t.id to t.name } ?: it.cityNames,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun approve(s: PlaceSuggestion) = decide(s, "approved", "")
    fun reject(s: PlaceSuggestion, reason: String) { if (reason.isNotBlank()) decide(s, "rejected", reason.trim()) }

    private fun decide(s: PlaceSuggestion, decision: String, reason: String) {
        if (_ui.value.busyId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busyId = s.id, error = null) }
            try {
                repo.decide(s.id, decision, reason)
                _ui.update { st ->
                    st.copy(
                        items = st.items.filterNot { it.id == s.id }, busyId = null,
                        approvedCount = if (decision == "approved") st.approvedCount + 1 else st.approvedCount,
                    )
                }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                val err = decisionError(classifyCallable(ex))
                _ui.update { it.copy(busyId = null, error = err.message) }
                if (err.reload) load() // the list was stale
            }
        }
    }
}

/** What the screen shows when a review decision fails, and whether the list must be reloaded. */
internal data class DecisionError(@StringRes val message: Int, val reload: Boolean)

internal fun decisionError(failure: CallableFailure): DecisionError = when (failure) {
    CallableFailure.GOOGLE_ONLY -> DecisionError(R.string.err_google_only, reload = false)
    CallableFailure.DENIED, CallableFailure.SELF_REVIEW -> DecisionError(R.string.err_no_permission, reload = false)
    // Any FAILED_PRECONDITION here means the suggestion was already reviewed or its category/city is gone.
    CallableFailure.PRECONDITION, CallableFailure.REPORT_CLAIMED, CallableFailure.REPORT_HANDLED, CallableFailure.REPORT_NOT_IN_REVIEW ->
        DecisionError(R.string.sugr_err_state, reload = true)
    else -> DecisionError(R.string.err_save, reload = false)
}
