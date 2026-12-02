package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SavedUi(
    val places: List<Place> = emptyList(),
    val loading: Boolean = true,
    @StringRes val error: Int? = null,
)

class SavedPlacesViewModel(private val uid: String, private val repo: PlacesRepository = PlacesRepository()) : ViewModel() {
    private val _ui = MutableStateFlow(SavedUi())
    val ui: StateFlow<SavedUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                _ui.update { it.copy(places = repo.savedPlaces(uid), loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun unsave(place: Place) {
        viewModelScope.launch {
            try {
                repo.setSaved(uid, place.id, false)
                _ui.update { s -> s.copy(places = s.places.filterNot { it.id == place.id }, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = R.string.err_action) }
            }
        }
    }
}
