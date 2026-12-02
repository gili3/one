package app.jarrabt.user

import app.jarrabt.data.SafetyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** In-memory set of users the signed-in user blocked; screens filter their content with it. */
object BlockList {
    private val repo by lazy { SafetyRepository() }
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    suspend fun load(uid: String) {
        _ids.value = emptySet()
        runCatching { repo.blockedIds(uid) }.onSuccess { _ids.value = it }
    }

    suspend fun block(uid: String, other: String) {
        repo.block(uid, other)
        _ids.update { it + other }
    }

    suspend fun unblock(uid: String, other: String) {
        repo.unblock(uid, other)
        _ids.update { it - other }
    }
}
