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

private class FakeAuditSource(var entries: List<AuditEntry> = emptyList()) : AuditSource {
    var fail = false
    var calls = 0

    override suspend fun audit(limit: Long): List<AuditEntry> {
        calls++
        if (fail) throw IllegalStateException("audit")
        return entries
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuditViewModelTest {
    private val entry = AuditEntry("a1", "u1", "approve", "experiences", "e1", "", 5L)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun loadsTheLogOnInit() {
        val vm = AuditViewModel(FakeAuditSource(listOf(entry)))
        assertEquals(listOf(entry), vm.ui.value.entries)
        assertFalse(vm.ui.value.loading)
        assertNull(vm.ui.value.error)
    }

    @Test fun failedLoadShowsAnErrorAndStopsLoading() {
        val vm = AuditViewModel(FakeAuditSource().apply { fail = true })
        assertTrue(vm.ui.value.entries.isEmpty())
        assertFalse(vm.ui.value.loading)
        assertEquals(R.string.err_load, vm.ui.value.error)
    }

    @Test fun retryAfterAFailureClearsTheErrorAndShowsTheEntries() {
        val fake = FakeAuditSource(listOf(entry)).apply { fail = true }
        val vm = AuditViewModel(fake)
        fake.fail = false
        vm.load()
        assertNull(vm.ui.value.error)
        assertEquals(listOf(entry), vm.ui.value.entries)
        assertEquals(2, fake.calls)
    }

    @Test fun aFailedReloadKeepsTheEntriesAlreadyShown() {
        val fake = FakeAuditSource(listOf(entry))
        val vm = AuditViewModel(fake)
        fake.fail = true
        vm.load()
        assertEquals(listOf(entry), vm.ui.value.entries)
        assertEquals(R.string.err_load, vm.ui.value.error)
    }
}
