package app.jarrabt.admin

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

/** Fake data layer: records calls and can be told to fail, so no Firebase is involved. */
private class FakeStaffSource(var members: List<StaffMember> = emptyList()) : StaffSource {
    var failLoad = false
    var failWrite = false
    val granted = mutableListOf<Triple<String, String, List<String>?>>()
    val revoked = mutableListOf<String>()
    var loads = 0
    var audit = SignInAudit(enabled = false, safeToEnable = true, withoutGoogle = emptyList())
    var failAudit = false

    override suspend fun signInAudit(): SignInAudit {
        if (failAudit) throw IllegalStateException("audit")
        return audit
    }

    override suspend fun staff(): List<StaffMember> {
        loads++
        if (failLoad) throw IllegalStateException("load")
        return members
    }

    override suspend fun findByEmail(email: String): FoundUser {
        if (email.trim() == "none@x.com") throw IllegalStateException("not found")
        return FoundUser("u1", email.trim(), "Ali", isStaff = false, isSuper = false)
    }

    override suspend fun setRole(uid: String, role: String, perms: List<String>?) {
        if (failWrite) throw IllegalStateException("write")
        granted += Triple(uid, role, perms)
    }

    override suspend fun removeRole(uid: String) {
        if (failWrite) throw IllegalStateException("write")
        revoked += uid
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class StaffViewModelTest {
    private val member = StaffMember("s1", "Sara", "moderator", listOf("reports.manage"))

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun loadsStaffOnInit() {
        val vm = StaffViewModel(FakeStaffSource(listOf(member)))
        assertEquals(listOf(member), vm.ui.value.staff)
        assertFalse(vm.ui.value.loading)
        assertNull(vm.ui.value.error)
    }

    @Test fun loadFailureShowsErrorAndStopsLoading() {
        val vm = StaffViewModel(FakeStaffSource().apply { failLoad = true })
        assertFalse(vm.ui.value.loading)
        assertEquals(R.string.err_load, vm.ui.value.error)
    }

    @Test fun grantCallsRepositoryThenReloads() {
        val fake = FakeStaffSource(listOf(member))
        val vm = StaffViewModel(fake)
        vm.grant("u1", "admin")
        assertEquals(listOf(Triple("u1", "admin", null)), fake.granted)
        assertEquals(2, fake.loads)
        assertEquals(R.string.rep_done, vm.ui.value.info)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun failedGrantKeepsErrorAndDoesNotReload() {
        val fake = FakeStaffSource(listOf(member)).apply { failWrite = true }
        val vm = StaffViewModel(fake)
        vm.grant("u1", "admin")
        assertTrue(fake.granted.isEmpty())
        assertEquals(1, fake.loads)
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun revokeCallsRepository() {
        val fake = FakeStaffSource(listOf(member))
        StaffViewModel(fake).revoke("s1")
        assertEquals(listOf("s1"), fake.revoked)
    }

    @Test fun emptyPermissionListIsIgnored() {
        val fake = FakeStaffSource(listOf(member))
        StaffViewModel(fake).updatePerms(member, emptyList())
        assertTrue(fake.granted.isEmpty())
    }

    @Test fun permissionUpdateKeepsTheRoleAndSendsTheList() {
        val fake = FakeStaffSource(listOf(member))
        StaffViewModel(fake).updatePerms(member, listOf("reports.manage", "audit.read"))
        assertEquals(listOf(Triple("s1", "moderator", listOf("reports.manage", "audit.read"))), fake.granted)
    }

    @Test fun blankSearchDoesNothingAndFoundUserIsClearedAfterGrant() {
        val vm = StaffViewModel(FakeStaffSource())
        vm.search("   ")
        assertNull(vm.ui.value.found)
        vm.search(" a@x.com ")
        assertEquals("a@x.com", vm.ui.value.found?.email)
        vm.grant("u1", "admin")
        assertNull(vm.ui.value.found)
    }

    @Test fun searchFailureShowsGenericSaveError() {
        val vm = StaffViewModel(FakeStaffSource())
        vm.search("none@x.com")
        assertNull(vm.ui.value.found)
        assertEquals(R.string.err_save, vm.ui.value.error)
    }

    // T12
    @Test fun signInAuditIsShownAndFailureReportsAnError() {
        val fake = FakeStaffSource(listOf(member)).apply { audit = SignInAudit(false, false, listOf("s1")) }
        val vm = StaffViewModel(fake)
        vm.checkSignIn()
        assertEquals(listOf("s1"), vm.ui.value.audit?.withoutGoogle)
        assertFalse(vm.ui.value.busy)
        fake.failAudit = true
        vm.checkSignIn()
        assertNull(vm.ui.value.audit)
        assertEquals(R.string.err_save, vm.ui.value.error)
    }
}
