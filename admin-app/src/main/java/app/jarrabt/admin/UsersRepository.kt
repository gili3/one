package app.jarrabt.admin

import app.jarrabt.auth.FUNCTIONS_REGION
import app.jarrabt.data.UserCursor
import app.jarrabt.data.UserDetail
import app.jarrabt.data.UserFilter
import app.jarrabt.data.UserPage
import app.jarrabt.data.parseUserDetail
import app.jarrabt.data.parseUserPage
import app.jarrabt.data.usersRequest
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

/** What [UsersViewModel] needs from the data layer; the seam that lets tests use a fake instead of Firebase. */
interface UsersSource {
    /** One page of accounts, newest first; with [email] the answer is that one account (or none) and [cursor] is ignored. */
    suspend fun page(filter: UserFilter, email: String? = null, cursor: UserCursor? = null): UserPage

    suspend fun detail(uid: String): UserDetail

    /** [hideContent] (ban only) also hides the account's experiences and comments; unbanning never restores them. */
    suspend fun setBanned(uid: String, banned: Boolean, reason: String, hideContent: Boolean)
}

/**
 * T27: the people of the app. Everything goes through callables because e-mail addresses live in Firebase Auth only and the ban
 * touches Auth, Firestore and the audit log together: `listUsers`, `getUserDetail` and `banUser` (all need `users.ban`).
 */
class UsersRepository(private val functions: FirebaseFunctions) : UsersSource {
    constructor() : this(FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    override suspend fun page(filter: UserFilter, email: String?, cursor: UserCursor?): UserPage =
        parseUserPage(functions.getHttpsCallable("listUsers").call(usersRequest(filter, email, cursor)).await().data)

    override suspend fun detail(uid: String): UserDetail =
        parseUserDetail(functions.getHttpsCallable("getUserDetail").call(mapOf("uid" to uid)).await().data)
            ?: throw IllegalStateException("getUserDetail returned no user")

    override suspend fun setBanned(uid: String, banned: Boolean, reason: String, hideContent: Boolean) =
        callBanUser(functions, uid, banned, reason, hideContent)
}
