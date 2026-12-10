package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Comment
import app.jarrabt.data.LikeEntry
import app.jarrabt.data.MAX_COMMENT_TEXT
import app.jarrabt.data.SocialRepository
import app.jarrabt.data.editedCommentText
import app.jarrabt.data.likeIsLiked
import app.jarrabt.data.likeShownCount
import app.jarrabt.data.replyParentId
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LikeUi(
    val liked: Boolean = false,
    val delta: Long = 0,
    /** The server count the screen had when [delta] began; once the server count differs, the delta is already part of it (U-07). */
    val baseCount: Long? = null,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
    /** edit.md §4: the app-wide state of this experience's like (`LikeStore`); null for the «مفيد» button, which keeps the delta above. */
    val entry: LikeEntry? = null,
)

/** The like count to show for a screen whose server data says [serverCount]: the shared state while it is fresh, else the server's number. */
internal fun LikeUi.countFor(serverCount: Long): Long =
    if (entry != null) likeShownCount(entry, serverCount, System.currentTimeMillis()) else shownLikeCount(serverCount, delta, baseCount)

/** The count to show: the server count plus my own not-yet-counted toggle, but never my toggle twice. */
internal fun shownLikeCount(serverCount: Long, delta: Long, baseCount: Long?): Long =
    (if (delta != 0L && baseCount != null && baseCount != serverCount) serverCount else serverCount + delta).coerceAtLeast(0L)

/** Drops a [LikeUi.delta] that the server count has caught up with, so the next toggle starts from the current server count. */
internal fun LikeUi.rebased(serverCount: Long): LikeUi =
    if (delta != 0L && baseCount != null && baseCount != serverCount) copy(delta = 0, baseCount = null) else this

/**
 * One per screen that shows an experience's like button. The state itself lives in [LikeStore] (one per experience id, shared by all
 * screens: edit.md §4), so this is only a window onto it: the optimistic flip, the rollback on failure and the count sync are the store's.
 */
class LikeViewModel(
    private val experienceId: String,
    private val uid: String,
    private val isGuest: Boolean,
    private val repo: SocialRepository = SocialRepository(),
) : ViewModel() {
    private val error = MutableStateFlow<Int?>(null)

    private fun uiOf(entry: LikeEntry?, err: Int?) = LikeUi(liked = likeIsLiked(entry), busy = entry?.pending ?: false, error = err, entry = entry)

    val ui: StateFlow<LikeUi> = combine(LikeStore.book, error) { book, err -> uiOf(book[experienceId], err) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, uiOf(LikeStore.book.value[experienceId], null))

    init {
        if (!isGuest) LikeStore.loadLiked(experienceId, uid, repo)
    }

    /** [serverCount] is the like count the screen shows right now (what its own data last said). */
    fun toggle(serverCount: Long) {
        if (isGuest) { error.value = R.string.like_guest; return }
        error.value = null
        LikeStore.toggle(experienceId, uid, serverCount, repo) { e -> error.value = actionErrorFor(e) }
    }
}

/** Batch 6: «مفيد», one per experience card. Same optimistic toggle as [LikeViewModel] (and the same [LikeUi] / [shownLikeCount]), on the `helpful` documents. */
class HelpfulViewModel(
    private val experienceId: String,
    private val uid: String,
    private val isGuest: Boolean,
    private val repo: SocialRepository = SocialRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(LikeUi())
    val ui: StateFlow<LikeUi> = _ui.asStateFlow()

    init {
        if (!isGuest) viewModelScope.launch {
            val on = runCatching { repo.isHelpful(experienceId, uid) }.getOrDefault(false)
            _ui.update { it.copy(liked = on) }
        }
    }

    fun toggle(serverCount: Long) {
        if (isGuest) { _ui.update { it.copy(error = R.string.helpful_guest) }; return }
        val s = _ui.value
        if (s.busy) return
        val target = !s.liked
        _ui.update {
            val r = it.rebased(serverCount)
            r.copy(liked = target, delta = r.delta + if (target) 1 else -1, baseCount = r.baseCount ?: serverCount, busy = true, error = null)
        }
        viewModelScope.launch {
            try {
                repo.setHelpful(experienceId, uid, target)
                _ui.update { it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(liked = !target, delta = it.delta + if (target) -1 else 1, busy = false, error = actionErrorFor(e)) }
            }
        }
    }
}

data class CommentsUi(
    /** Oldest first; flat. [threadComments] turns it into threads for display. */
    val comments: List<Comment> = emptyList(),
    val input: String = "",
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingOlder: Boolean = false,
    val endReached: Boolean = true,
    val sending: Boolean = false,
    /** The comment the input box answers, or null for a new top-level comment. */
    val replyTo: Comment? = null,
    val editingId: String? = null,
    val editText: String = "",
    val saving: Boolean = false,
    /** Why the list could not load (shown with a retry button and the reason code). */
    @StringRes val error: Int? = null,
    /** Why send / edit / delete failed (shown as a line, without a retry that would reload the list). */
    @StringRes val actionError: Int? = null,
)

/** Newer data wins: [fresh] replaces the same ids in [current], older loaded comments stay, and the result is oldest first. */
internal fun mergeComments(current: List<Comment>, fresh: List<Comment>): List<Comment> =
    (current.associateBy { it.id } + fresh.associateBy { it.id }).values.sortedBy { it.createdAtMillis }

class CommentsViewModel(
    private val experienceId: String,
    private val uid: String,
    private val repo: SocialRepository = SocialRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(CommentsUi())
    val ui: StateFlow<CommentsUi> = _ui.asStateFlow()
    private var cursor: DocumentSnapshot? = null

    init { load() }

    /** First page; the retry button and the first open. Keeps nothing from before. */
    fun load() = fetchFirst { _ui.update { it.copy(loading = true, error = null, actionError = null) } }

    /** Pull to refresh: the list stays on screen while the new first page loads. */
    fun refresh() {
        if (_ui.value.refreshing) return
        fetchFirst { _ui.update { it.copy(refreshing = true, actionError = null) } }
    }

    private fun fetchFirst(markBusy: () -> Unit) {
        viewModelScope.launch {
            markBusy()
            try {
                val page = repo.commentsPage(experienceId)
                cursor = page.cursor
                _ui.update { it.copy(comments = page.items, endReached = page.endReached, loading = false, refreshing = false, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("comments.load", e)
                // A failed refresh keeps the list that is already shown; only an empty screen gets the error with retry.
                _ui.update { it.copy(loading = false, refreshing = false, error = if (it.comments.isEmpty()) R.string.err_load else null, actionError = if (it.comments.isEmpty()) null else R.string.err_load) }
            }
        }
    }

    /** The next older page, appended at the top of the list. */
    fun loadOlder() {
        val s = _ui.value
        if (s.loadingOlder || s.endReached || cursor == null) return
        viewModelScope.launch {
            _ui.update { it.copy(loadingOlder = true, actionError = null) }
            try {
                val page = repo.commentsPage(experienceId, cursor)
                cursor = page.cursor ?: cursor
                _ui.update { it.copy(comments = mergeComments(it.comments, page.items), endReached = page.endReached, loadingOlder = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("comments.older", e)
                _ui.update { it.copy(loadingOlder = false, actionError = R.string.err_load) }
            }
        }
    }

    fun setInput(t: String) = _ui.update { it.copy(input = t.take(MAX_COMMENT_TEXT)) }

    /** Answer [c]; a reply to a reply is filed in the same thread. */
    fun startReply(c: Comment) = _ui.update { it.copy(replyTo = c, editingId = null, editText = "") }

    fun cancelReply() = _ui.update { it.copy(replyTo = null) }

    fun send() {
        val s = _ui.value
        val text = s.input.trim()
        if (text.isEmpty() || s.sending) return
        val parentId = s.replyTo?.let { replyParentId(it, s.comments) }
        viewModelScope.launch {
            _ui.update { it.copy(sending = true, actionError = null) }
            try {
                repo.addComment(experienceId, uid, text, parentId)
                _ui.update { it.copy(input = "", replyTo = null, sending = false) }
                // The newest page now holds the new comment; older pages already loaded stay.
                val page = repo.commentsPage(experienceId)
                _ui.update { it.copy(comments = mergeComments(it.comments, page.items)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("comments.send", e)
                _ui.update { it.copy(sending = false, actionError = actionErrorFor(e)) }
            }
        }
    }

    fun startEdit(c: Comment) {
        if (c.userId != uid) return
        _ui.update { it.copy(editingId = c.id, editText = c.text, replyTo = null, actionError = null) }
    }

    fun setEditText(t: String) = _ui.update { it.copy(editText = t.take(MAX_COMMENT_TEXT)) }

    fun cancelEdit() = _ui.update { it.copy(editingId = null, editText = "") }

    fun saveEdit() {
        val s = _ui.value
        val id = s.editingId ?: return
        val original = s.comments.firstOrNull { it.id == id } ?: return
        if (original.userId != uid || s.saving) return
        val text = editedCommentText(original.text, s.editText)
        if (text == null) { // empty, too long, or unchanged: nothing to save, so only an unchanged edit just closes
            if (s.editText.trim() == original.text.trim()) cancelEdit()
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(saving = true, actionError = null) }
            try {
                repo.updateCommentText(id, text)
                _ui.update { u -> u.copy(comments = u.comments.map { c -> if (c.id == id) c.copy(text = text) else c }, editingId = null, editText = "", saving = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("comments.edit", e)
                _ui.update { it.copy(saving = false, actionError = actionErrorFor(e)) }
            }
        }
    }

    fun delete(c: Comment) {
        if (c.userId != uid) return
        viewModelScope.launch {
            try {
                repo.deleteComment(c.id)
                _ui.update { s -> s.copy(comments = s.comments - c, replyTo = if (s.replyTo?.id == c.id) null else s.replyTo) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("comments.delete", e)
                _ui.update { it.copy(actionError = actionErrorFor(e)) }
            }
        }
    }
}
