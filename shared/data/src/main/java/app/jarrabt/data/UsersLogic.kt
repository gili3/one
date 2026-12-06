package app.jarrabt.data

/** T27: which accounts the admin «المستخدمون» tab lists. [wire] is the value the `listUsers` callable expects. */
enum class UserFilter(val wire: String) { ALL("all"), BANNED("banned") }

/** Exact position in the list (timestamp + uid), sent back to get the next page; the server never skips users created together. */
data class UserCursor(val seconds: Long, val nanos: Int, val uid: String)

data class UserRow(
    val uid: String,
    val displayName: String,
    val photoUrl: String,
    /** Comes from Firebase Auth (never stored in Firestore); null when the account has none. */
    val email: String?,
    val banned: Boolean,
    /** Auth and Firestore disagree about the ban (a half-finished one); banning or unbanning again repairs it. */
    val inconsistent: Boolean,
    val staff: Boolean,
    val createdAtMillis: Long?,
)

/** [cursor] is null on the last page. */
data class UserPage(val rows: List<UserRow>, val cursor: UserCursor?)

data class UserHistoryEntry(val action: String, val actorId: String, val note: String, val atMillis: Long?)

data class UserCounts(val experiences: Int, val hiddenExperiences: Int, val comments: Int, val hiddenComments: Int)

data class UserDetail(val user: UserRow, val counts: UserCounts, val history: List<UserHistoryEntry>)

private val EMAIL = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")

/** Same shape check as the server (`parseUsersQuery`): the search box only sends what the server accepts. */
fun looksLikeEmail(text: String): Boolean = text.length <= 200 && EMAIL.matches(text.trim())

/** The name to show for an account: its display name, else its e-mail, else the uid (never blank). */
fun userTitle(row: UserRow): String = row.displayName.ifBlank { row.email ?: row.uid }

/**
 * Whether the ban button is offered. The server refuses staff accounts anyway (`banUser`), so this only avoids a button that
 * would fail; [permitted] is the `users.ban` permission of whoever is looking.
 */
fun canBanUser(row: UserRow, selfUid: String?, permitted: Boolean): Boolean = permitted && !row.staff && row.uid != selfUid

private fun Map<*, *>.text(key: String): String = (this[key] as? String).orEmpty()

private fun Map<*, *>.whole(key: String): Int = ((this[key] as? Number)?.toLong() ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

/** A row from the callable's answer; one without a uid is dropped (nothing could be done with it). */
fun parseUserRow(raw: Any?): UserRow? {
    val m = raw as? Map<*, *> ?: return null
    val uid = m.text("uid").takeIf { it.isNotBlank() } ?: return null
    return UserRow(
        uid = uid, displayName = m.text("displayName"), photoUrl = m.text("photoUrl"),
        email = m.text("email").takeIf { it.isNotBlank() },
        banned = m["banned"] == true, inconsistent = m["inconsistent"] == true, staff = m["staff"] == true,
        createdAtMillis = (m["createdAtMillis"] as? Number)?.toLong(),
    )
}

fun parseUserCursor(raw: Any?): UserCursor? {
    val m = raw as? Map<*, *> ?: return null
    val seconds = (m["seconds"] as? Number)?.toLong() ?: return null
    val nanos = (m["nanos"] as? Number)?.toInt() ?: return null
    val uid = m.text("uid").takeIf { it.isNotBlank() } ?: return null
    return UserCursor(seconds, nanos, uid)
}

fun parseUserPage(raw: Any?): UserPage {
    val m = raw as? Map<*, *> ?: return UserPage(emptyList(), null)
    return UserPage((m["rows"] as? List<*>).orEmpty().mapNotNull(::parseUserRow), parseUserCursor(m["cursor"]))
}

/** Null when the answer has no usable user. */
fun parseUserDetail(raw: Any?): UserDetail? {
    val m = raw as? Map<*, *> ?: return null
    val user = parseUserRow(m["user"]) ?: return null
    val c = m["counts"] as? Map<*, *>
    val counts = UserCounts(
        experiences = c?.whole("experiences") ?: 0, hiddenExperiences = c?.whole("hiddenExperiences") ?: 0,
        comments = c?.whole("comments") ?: 0, hiddenComments = c?.whole("hiddenComments") ?: 0,
    )
    val history = (m["history"] as? List<*>).orEmpty().mapNotNull { h ->
        (h as? Map<*, *>)?.let { UserHistoryEntry(it.text("action"), it.text("actorId"), it.text("note"), (it["atMillis"] as? Number)?.toLong()) }
    }
    return UserDetail(user, counts, history)
}

/** The request body of `listUsers`; an e-mail lookup has no cursor. */
fun usersRequest(filter: UserFilter, email: String?, cursor: UserCursor?): Map<String, Any> = buildMap {
    put("filter", filter.wire)
    if (email != null) put("email", email.trim())
    else if (cursor != null) put("cursor", mapOf("seconds" to cursor.seconds, "nanos" to cursor.nanos, "uid" to cursor.uid))
}

/** The list after a ban or unban of [uid]: the row changes, and under the «banned» filter an unbanned account leaves the list. */
fun applyBanToList(rows: List<UserRow>, uid: String, banned: Boolean, filter: UserFilter): List<UserRow> =
    if (!banned && filter == UserFilter.BANNED) rows.filterNot { it.uid == uid }
    else rows.map { if (it.uid == uid) it.copy(banned = banned, inconsistent = false) else it }
