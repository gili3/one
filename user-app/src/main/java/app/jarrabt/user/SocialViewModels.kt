package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Comment
import app.jarrabt.data.MAX_COMMENT_TEXT
import app.jarrabt.data.SocialRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LikeUi(val liked: Boolean = false, val delta: Long = 0, val busy: Boolean = false, @StringRes val error: Int? = null)

/** One per experience card: loads whether I liked it and toggles optimistically (count shown = server count + delta). */
class LikeViewModel(
    private val experienceId: String,
    private val uid: String,
    private val isGuest: Boolean,
    private val repo: SocialRepository = SocialRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(LikeUi())
    val ui: StateFlow<LikeUi> = _ui.asStateFlow()

    init {
        if (!isGuest) viewModelScope.launch {
            val liked = runCatching { repo.isLiked(experienceId, uid) }.getOrDefault(false)
            _ui.update { it.copy(liked = liked) }
        }
    }

    fun toggle() {
        if (isGuest) { _ui.update { it.copy(error = R.string.like_guest) }; return }
        val s = _ui.value
        if (s.busy) return
        val target = !s.liked
        _ui.update { it.copy(liked = target, delta = it.delta + if (target) 1 else -1, busy = true, error = null) }
        viewModelScope.launch {
            try {
                repo.setLiked(experienceId, uid, target)
                _ui.update { it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(liked = !target, delta = it.delta + if (target) -1 else 1, busy = false, error = R.string.err_action) }
            }
        }
    }
}

data class CommentsUi(
    val comments: List<Comment> = emptyList(),
    val input: String = "",
    val loading: Boolean = true,
    val sending: Boolean = false,
    @StringRes val error: Int? = null,
)

class CommentsViewModel(
    private val experienceId: String,
    private val uid: String,
    private val repo: SocialRepository = SocialRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(CommentsUi())
    val ui: StateFlow<CommentsUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val list = repo.comments(experienceId)
                _ui.update { it.copy(comments = list, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun setInput(t: String) = _ui.update { it.copy(input = t.take(MAX_COMMENT_TEXT)) }

    fun send() {
        val text = _ui.value.input.trim()
        if (text.isEmpty() || _ui.value.sending) return
        viewModelScope.launch {
            _ui.update { it.copy(sending = true, error = null) }
            try {
                repo.addComment(experienceId, uid, text)
                _ui.update { it.copy(input = "", sending = false) }
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(sending = false, error = R.string.err_action) }
            }
        }
    }

    fun delete(c: Comment) {
        if (c.userId != uid) return
        viewModelScope.launch {
            try {
                repo.deleteComment(c.id)
                _ui.update { s -> s.copy(comments = s.comments - c) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = R.string.err_action) }
            }
        }
    }
}
