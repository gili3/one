package app.jarrabt.user

import app.jarrabt.data.LikeEntry
import app.jarrabt.data.SocialRepository
import app.jarrabt.data.likeBegin
import app.jarrabt.data.likeCommitted
import app.jarrabt.data.likeLoaded
import app.jarrabt.data.likeRolledBack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * edit.md §4 / §9: the single like state of the app, keyed by experience id and read by every screen (home, place page, experience
 * detail). The rules of the state are the pure functions in `LikeBook.kt`; this object only holds the map, owns the writes and
 * drops everything when another account signs in (like [BlockList], U-01).
 *
 * The write runs in this object's own scope, not in a screen's ViewModel: leaving the screen right after a tap must not cancel the
 * write, and a failure must still roll the state back for the screens that are left.
 */
object LikeStore {
    private val _book = MutableStateFlow<Map<String, LikeEntry>>(emptyMap())
    val book: StateFlow<Map<String, LikeEntry>> = _book.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var owner: String? = null

    /** The account the map belongs to; another account never sees it. */
    fun switchTo(uid: String) {
        if (uid == owner) return
        owner = uid
        _book.value = emptyMap()
    }

    /** First load of «do I like it»; a no-op when already known. */
    fun loadLiked(experienceId: String, uid: String, repo: SocialRepository) {
        if (_book.value.containsKey(experienceId)) return
        scope.launch {
            val liked = runCatching { repo.isLiked(experienceId, uid) }.getOrNull() ?: return@launch
            if (owner == uid) _book.update { likeLoaded(it, experienceId, liked) }
        }
    }

    /**
     * Optimistic toggle: the state flips now, the write follows, and a failure puts the state back and calls [onFailure].
     * [serverCount] is the count the tapped screen shows. A tap while a write for this experience is running does nothing.
     */
    fun toggle(experienceId: String, uid: String, serverCount: Long, repo: SocialRepository, onFailure: (Throwable) -> Unit) {
        if (owner != uid) return
        var target = false
        var started = false
        _book.update { current ->
            val begun = likeBegin(current, experienceId, serverCount, System.currentTimeMillis())
            if (begun == null) current else { target = begun.target; started = true; begun.book }
        }
        if (!started) return
        scope.launch {
            try {
                repo.setLiked(experienceId, uid, target)
                if (owner == uid) _book.update { likeCommitted(it, experienceId, System.currentTimeMillis()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("like.toggle", e)
                if (owner == uid) _book.update { likeRolledBack(it, experienceId, System.currentTimeMillis()) }
                onFailure(e)
            }
        }
    }
}
