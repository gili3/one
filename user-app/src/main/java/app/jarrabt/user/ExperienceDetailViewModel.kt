package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.SavedRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [experience] == null with no failure means «not available»: deleted, not approved, or refused by the rules. */
data class ExperienceDetailUi(
    val loading: Boolean = true,
    val experience: Experience? = null,
    val failed: Boolean = false,
    /** «حفظ التجربة» (edit.md §4): a bookmark of the experience, apart from the place favourites. */
    val saved: Boolean = false,
    val saveBusy: Boolean = false,
    val saveFailed: Boolean = false,
)

/** [uid] is blank for guests: they cannot save, so no saved state is read. */
class ExperienceDetailViewModel(
    private val id: String,
    private val uid: String,
    private val repo: ExperiencesRepository = ExperiencesRepository(),
    private val saved: SavedRepository = SavedRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(ExperienceDetailUi())
    val ui: StateFlow<ExperienceDetailUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false) }
            try {
                val exp = repo.get(id)
                // A failed saved-state read must not hide the experience itself: treat it as «not saved».
                val isSaved = exp != null && uid.isNotBlank() && runCatching { saved.isExperienceSaved(uid, id) }.getOrDefault(false)
                _ui.update { it.copy(loading = false, experience = exp, saved = isSaved) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("experience.load", e)
                _ui.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    /** Saves or unsaves; the button flips only after Firestore accepted the write (a bookmark has no count to keep in step). */
    fun toggleSaved() {
        val s = _ui.value
        if (uid.isBlank() || s.experience == null || s.saveBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(saveBusy = true, saveFailed = false) }
            try {
                saved.setExperienceSaved(uid, id, !s.saved)
                _ui.update { it.copy(saved = !s.saved, saveBusy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("experience.save", e)
                _ui.update { it.copy(saveBusy = false, saveFailed = true) }
            }
        }
    }
}
