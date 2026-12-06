package app.jarrabt.user

import app.jarrabt.data.SafetyRepository
import app.jarrabt.data.retryLoad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** In-memory set of users the signed-in user blocked; screens filter their content with it. */
object BlockList {
    private val repo by lazy { SafetyRepository() }
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    /** The account the set belongs to. A set is never shown to another account (U-01). */
    private var owner: String? = null

    /** Called as soon as the signed-in account is known, before anything is drawn: another account's list is dropped at once. */
    fun switchTo(uid: String) {
        if (uid == owner) return
        owner = uid
        _ids.value = emptySet()
    }

    /**
     * Loads the list, retrying a few times on failure. A failed load keeps the last list of this same account instead of
     * emptying it (N-03): emptying would show blocked users' content again.
     */
    suspend fun load(uid: String) {
        switchTo(uid)
        val loaded = retryLoad { repo.blockedIds(uid) } ?: return
        if (owner == uid) _ids.value = loaded
    }

    suspend fun block(uid: String, other: String) {
        repo.block(uid, other)
        if (owner == uid) _ids.update { it + other }
    }

    suspend fun unblock(uid: String, other: String) {
        repo.unblock(uid, other)
        if (owner == uid) _ids.update { it - other }
    }
}
