package app.jarrabt.admin

import app.jarrabt.data.UserCounts
import app.jarrabt.data.UserCursor
import app.jarrabt.data.UserDetail
import app.jarrabt.data.UserFilter
import app.jarrabt.data.UserHistoryEntry
import app.jarrabt.data.UserPage
import app.jarrabt.data.UserRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun user(uid: String, banned: Boolean = false, staff: Boolean = false) = UserRow(
    uid = uid, displayName = "N$uid", photoUrl = "", email = "$uid@x.co", banned = banned, inconsistent = false, staff = staff, createdAtMillis = 1L,
)

private data class BanCall(val uid: String, val banned: Boolean, val reason: String, val hideContent: Boolean)

private class FakeUsersSource(var rows: List<UserRow> = emptyList()) : UsersSource {
    val pages = mutableListOf<Triple<UserFilter, String?, UserCursor?>>()
    val bans = mutableListOf<BanCall>()
    var detailCalls = 0
    var failPage = false
    var failDetail = false
    var failBan: Exception? = null
    /** Rows served per call: the first call gets the first chunk, and a cursor is returned while chunks remain. */
    var chunks: List<List<UserRow>>? = null

    override suspend fun page(filter: UserFilter, email: String?, cursor: UserCursor?): UserPage {
        pages += Triple(filter, email, cursor)
        if (failPage) throw IllegalStateException("page")
        chunks?.let { cs ->
            val i = if (cursor == null) 0 else cs.indexOfFirst { c -> c.last().uid == cursor.uid } + 1
            return UserPage(cs[i], if (i < cs.lastIndex) UserCursor(1L, 0, cs[i].last().uid) else null)
        }
        val shown = rows.filter { (filter == UserFilter.ALL || it.banned) && (email == null || it.email == email) }
        return UserPage(shown, null)
    }

    override suspend fun detail(uid: String): UserDetail {
        detailCalls++
        if (failDetail) throw IllegalStateException("detail")
        val row = rows.first { it.uid == uid }
        return UserDetail(row, UserCounts(3, 1, 5, 0), listOf(UserHistoryEntry("ban_user", "m1", "spam", 9L)))
    }

    override suspend fun setBanned(uid: String, banned: Boolean, reason: String, hideContent: Boolean) {
        failBan?.let { throw it }
        bans += BanCall(uid, banned, reason, hideContent)
        rows = rows.map { if (it.uid == uid) it.copy(banned = banned) else it }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class UsersViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(fake: FakeUsersSource, me: String? = "me") = UsersViewModel(fake) { me }

    @Test fun loadsTheFirstPage() {
        val fake = FakeUsersSource(listOf(user("a"), user("b")))
        val vm = vm(fake)
        assertEquals(listOf("a", "b"), vm.ui.value.rows.map { it.uid })
        assertTrue(vm.ui.value.endReached)
        assertFalse(vm.ui.value.loading)
        assertEquals(listOf(Triple(UserFilter.ALL, null, null)), fake.pages)
    }

    @Test fun loadFailureShowsTheInlineError() {
        val vm = vm(FakeUsersSource().apply { failPage = true })
        assertEquals(R.string.err_load, vm.ui.value.error)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun loadMoreAppendsTheNextPageWithTheCursor() {
        val fake = FakeUsersSource().apply { chunks = listOf(listOf(user("a"), user("b")), listOf(user("c"))) }
        val vm = vm(fake)
        assertFalse(vm.ui.value.endReached)
        vm.loadMore()
        assertEquals(listOf("a", "b", "c"), vm.ui.value.rows.map { it.uid })
        assertTrue(vm.ui.value.endReached)
        assertEquals(UserCursor(1L, 0, "b"), fake.pages.last().third)
        vm.loadMore() // nothing more: no call
        assertEquals(2, fake.pages.size)
    }

    @Test fun theBannedFilterReloadsAndClearsTheSearch() {
        val fake = FakeUsersSource(listOf(user("a"), user("b", banned = true)))
        val vm = vm(fake)
        vm.setQuery("b@x.co"); vm.search()
        assertEquals("b@x.co", vm.ui.value.searchedEmail)
        vm.select(UserFilter.BANNED)
        assertNull(vm.ui.value.searchedEmail)
        assertEquals("", vm.ui.value.query)
        assertEquals(listOf("b"), vm.ui.value.rows.map { it.uid })
        assertEquals(UserFilter.BANNED, fake.pages.last().first)
    }

    @Test fun searchNeedsAWholeEmailAndSendsItLowerCased() {
        val fake = FakeUsersSource(listOf(user("a"), user("b")))
        val vm = vm(fake)
        vm.setQuery("not an email"); vm.search()
        assertTrue(vm.ui.value.invalidEmail)
        assertEquals(1, fake.pages.size) // nothing was sent
        vm.setQuery("  A@x.co "); vm.search()
        assertFalse(vm.ui.value.invalidEmail)
        assertEquals("a@x.co", fake.pages.last().second)
        assertEquals(listOf("a"), vm.ui.value.rows.map { it.uid })
        assertTrue(vm.ui.value.endReached)
    }

    @Test fun anEmptySearchBoxShowsTheListAgain() {
        val fake = FakeUsersSource(listOf(user("a"), user("b")))
        val vm = vm(fake)
        vm.setQuery("a@x.co"); vm.search()
        vm.setQuery(""); vm.search()
        assertNull(vm.ui.value.searchedEmail)
        assertEquals(listOf("a", "b"), vm.ui.value.rows.map { it.uid })
        vm.search() // already the list: no extra reload
        assertEquals(3, fake.pages.size)
    }

    @Test fun editingTheBoxClearsTheInvalidMark() {
        val vm = vm(FakeUsersSource())
        vm.setQuery("x"); vm.search()
        assertTrue(vm.ui.value.invalidEmail)
        vm.setQuery("xy")
        assertFalse(vm.ui.value.invalidEmail)
    }

    @Test fun openingAnAccountLoadsItsDetail() {
        val fake = FakeUsersSource(listOf(user("a")))
        val vm = vm(fake)
        vm.open(vm.ui.value.rows[0])
        assertEquals(UserCounts(3, 1, 5, 0), vm.ui.value.detail?.counts)
        assertEquals("a", vm.ui.value.opened?.uid)
        assertFalse(vm.ui.value.detailLoading)
        vm.close()
        assertNull(vm.ui.value.opened)
        assertNull(vm.ui.value.detail)
    }

    @Test fun aFailedDetailCanBeRetried() {
        val fake = FakeUsersSource(listOf(user("a"))).apply { failDetail = true }
        val vm = vm(fake)
        vm.open(vm.ui.value.rows[0])
        assertTrue(vm.ui.value.detailFailed)
        fake.failDetail = false
        vm.retryDetail()
        assertFalse(vm.ui.value.detailFailed)
        assertEquals(UserCounts(3, 1, 5, 0), vm.ui.value.detail?.counts)
    }

    @Test fun banNeedsAReasonAndSendsTheHideChoice() {
        val fake = FakeUsersSource(listOf(user("a")))
        val vm = vm(fake)
        vm.open(vm.ui.value.rows[0])
        vm.ban("   ", hideContent = true)
        assertTrue(fake.bans.isEmpty())
        vm.ban(" spam ", hideContent = true)
        assertEquals(listOf(BanCall("a", true, "spam", true)), fake.bans)
        assertTrue(vm.ui.value.rows[0].banned)
        assertTrue(vm.ui.value.opened!!.banned)
        assertFalse(vm.ui.value.busy)
        assertEquals(2, fake.detailCalls) // reloaded to show the new history entry
    }

    @Test fun unbanNeedsNoReasonAndNeverHidesAnything() {
        val fake = FakeUsersSource(listOf(user("a", banned = true)))
        val vm = vm(fake)
        vm.open(vm.ui.value.rows[0])
        vm.unban("")
        assertEquals(listOf(BanCall("a", false, "", false)), fake.bans)
        assertFalse(vm.ui.value.opened!!.banned)
    }

    @Test fun unbanningUnderTheBannedFilterRemovesTheRow() {
        val fake = FakeUsersSource(listOf(user("a", banned = true), user("b", banned = true)))
        val vm = vm(fake)
        vm.select(UserFilter.BANNED)
        vm.open(vm.ui.value.rows[0])
        vm.unban("ok")
        assertEquals(listOf("b"), vm.ui.value.rows.map { it.uid })
    }

    @Test fun staffAndOneselfAreNeverSentToTheServer() {
        val fake = FakeUsersSource(listOf(user("s", staff = true), user("me")))
        val vm = vm(fake, me = "me")
        assertFalse(vm.canBan(fake.rows[0]))
        assertFalse(vm.canBan(fake.rows[1]))
        vm.open(vm.ui.value.rows[0]); vm.ban("x", false)
        vm.open(vm.ui.value.rows[1]); vm.ban("x", false)
        assertTrue(fake.bans.isEmpty())
    }

    @Test fun aFailedBanKeepsTheRowAndShowsTheReason() {
        val fake = FakeUsersSource(listOf(user("a")))
        val vm = vm(fake)
        vm.open(vm.ui.value.rows[0])
        fake.failBan = IllegalStateException("boom")
        vm.ban("spam", false)
        assertFalse(vm.ui.value.rows[0].banned)
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun errorsAreToldApart() {
        assertEquals(R.string.err_ban_staff, usersErrorFor(CallableFailure.PRECONDITION))
        assertEquals(R.string.err_user_missing, usersErrorFor(CallableFailure.NOT_FOUND))
        assertEquals(R.string.err_google_only, usersErrorFor(CallableFailure.GOOGLE_ONLY))
        assertEquals(R.string.err_no_permission, usersErrorFor(CallableFailure.DENIED))
        assertEquals(R.string.err_save, usersErrorFor(CallableFailure.OTHER))
    }
}
