package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.auth.FUNCTIONS_REGION
import app.jarrabt.data.PlaceSuggestion
import app.jarrabt.data.PlaceSuggestionDraft
import app.jarrabt.data.PlaceSuggestionsRepository
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.SuggestionIssue
import app.jarrabt.data.Taxon
import app.jarrabt.data.MAX_SUGGESTION_ADDRESS
import app.jarrabt.data.MAX_SUGGESTION_DESCRIPTION
import app.jarrabt.data.MAX_SUGGESTION_NAME
import app.jarrabt.data.MAX_SUGGESTION_PHONE
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/** Sends a suggestion through the `suggestPlace` callable (validation and the pending cap live on the server). */
class SuggestPlaceRepository(private val functions: FirebaseFunctions) {
    constructor() : this(FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    suspend fun submit(d: PlaceSuggestionDraft) {
        functions.getHttpsCallable("suggestPlace").call(
            mapOf(
                "name" to d.name.trim(), "categoryId" to d.categoryId, "cityId" to d.cityId,
                "address" to d.address.trim(), "phone" to d.phone.trim(), "description" to d.description.trim(),
                "lat" to d.lat, "lng" to d.lng,
            ),
        ).await()
    }
}

data class SuggestPlaceUi(
    val loading: Boolean = true,
    val cities: List<Taxon> = emptyList(),
    val categories: List<Taxon> = emptyList(),
    val draft: PlaceSuggestionDraft = PlaceSuggestionDraft(),
    /** Shown only after the first submit attempt, so an empty form does not start red. */
    val showIssue: Boolean = false,
    val submitting: Boolean = false,
    val sent: Boolean = false,
    @StringRes val error: Int? = null,
) {
    val issue: SuggestionIssue? get() = draft.firstIssue()
}

@StringRes
fun SuggestionIssue.message(): Int = when (this) {
    SuggestionIssue.NAME -> R.string.sug_issue_name
    SuggestionIssue.CATEGORY -> R.string.sug_issue_category
    SuggestionIssue.CITY -> R.string.sug_issue_city
    SuggestionIssue.LOCATION -> R.string.sug_issue_location
}

class SuggestPlaceViewModel(
    private val places: PlacesRepository = PlacesRepository(),
    private val repo: SuggestPlaceRepository = SuggestPlaceRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(SuggestPlaceUi())
    val ui: StateFlow<SuggestPlaceUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val cities = places.cities()
                val categories = places.categories()
                _ui.update { s ->
                    // A single city (the launch market) needs no choice.
                    val city = s.draft.cityId.ifBlank { cities.singleOrNull()?.id.orEmpty() }
                    s.copy(cities = cities, categories = categories, draft = s.draft.copy(cityId = city), loading = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    private fun edit(f: (PlaceSuggestionDraft) -> PlaceSuggestionDraft) = _ui.update { it.copy(draft = f(it.draft), error = null) }
    fun setName(v: String) = edit { it.copy(name = v.take(MAX_SUGGESTION_NAME)) }
    fun setCategory(id: String) = edit { it.copy(categoryId = id) }
    fun setCity(id: String) = edit { it.copy(cityId = id) }
    fun setAddress(v: String) = edit { it.copy(address = v.take(MAX_SUGGESTION_ADDRESS)) }
    fun setPhone(v: String) = edit { it.copy(phone = v.take(MAX_SUGGESTION_PHONE)) }
    fun setDescription(v: String) = edit { it.copy(description = v.take(MAX_SUGGESTION_DESCRIPTION)) }
    fun setLocation(lat: Double, lng: Double) = edit { it.copy(lat = lat, lng = lng) }

    fun submit() {
        val s = _ui.value
        if (s.submitting) return
        if (s.issue != null) { _ui.update { it.copy(showIssue = true) }; return }
        viewModelScope.launch {
            _ui.update { it.copy(submitting = true, error = null) }
            try {
                repo.submit(s.draft)
                _ui.update { it.copy(submitting = false, sent = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(submitting = false, error = errorFor(e)) }
            }
        }
    }

    /** After the confirmation: a fresh form for the next suggestion (the loaded cities/categories are kept). */
    fun reset() = _ui.update {
        it.copy(draft = PlaceSuggestionDraft(cityId = it.cities.singleOrNull()?.id.orEmpty()), showIssue = false, sent = false, error = null)
    }

    private fun errorFor(e: Exception): Int {
        val code = (e as? FirebaseFunctionsException)?.code
        return when (code) {
            FirebaseFunctionsException.Code.PERMISSION_DENIED, FirebaseFunctionsException.Code.UNAUTHENTICATED -> R.string.err_sug_guest
            FirebaseFunctionsException.Code.FAILED_PRECONDITION -> R.string.err_sug_verify
            FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> R.string.err_sug_limit
            FirebaseFunctionsException.Code.ALREADY_EXISTS -> R.string.err_sug_duplicate
            FirebaseFunctionsException.Code.INVALID_ARGUMENT -> R.string.err_sug_invalid
            else -> R.string.err_sug_generic
        }
    }
}

data class MySuggestionsUi(
    val loading: Boolean = true,
    val items: List<PlaceSuggestion> = emptyList(),
    @StringRes val error: Int? = null,
)

class MySuggestionsViewModel(
    private val uid: String,
    private val repo: PlaceSuggestionsRepository = PlaceSuggestionsRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(MySuggestionsUi())
    val ui: StateFlow<MySuggestionsUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val items = repo.mine(uid)
                _ui.update { it.copy(items = items, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }
}
