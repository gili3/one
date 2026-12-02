package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [event] == null with no failure means "not available": deleted, cancelled or not published (the rules hide those). */
data class EventDetailUi(val loading: Boolean = true, val event: Event? = null, val failed: Boolean = false)

class EventDetailViewModel(private val id: String, private val repo: EventsRepository) : ViewModel() {
    constructor(id: String) : this(id, EventsRepository())

    private val _ui = MutableStateFlow(EventDetailUi())
    val ui: StateFlow<EventDetailUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false) }
            try {
                val event = repo.event(id)
                _ui.update { it.copy(loading = false, event = event) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, failed = true) }
            }
        }
    }
}
