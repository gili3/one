package app.jarrabt.admin

import app.jarrabt.data.MaintenanceSource
import app.jarrabt.data.MaintenanceState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CompletableDeferred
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

private class FakeMaintenanceSource(var enabled: Boolean = false) : MaintenanceSource {
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    /** When set, writes wait for it (to test the busy state). */
    var gate: CompletableDeferred<Unit>? = null
    val writes = mutableListOf<Pair<Boolean, String>>()

    override suspend fun maintenance(): MaintenanceState {
        readFailure?.let { throw it }
        return MaintenanceState(enabled)
    }

    override suspend fun setMaintenance(enabled: Boolean, staffUid: String) {
        gate?.await()
        writeFailure?.let { throw it }
        writes += enabled to staffUid
        this.enabled = enabled
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MaintenanceViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun readsTheCurrentStateOnInit() {
        val vm = MaintenanceViewModel(FakeMaintenanceSource(enabled = true))
        assertEquals(true, vm.ui.value.enabled)
        assertFalse(vm.ui.value.loading)
        assertNull(vm.ui.value.error)
    }

    @Test fun failedReadLeavesTheSwitchUnknown() {
        val vm = MaintenanceViewModel(FakeMaintenanceSource().apply { readFailure = IllegalStateException("x") })
        assertNull(vm.ui.value.enabled) // never shown in a guessed position
        assertFalse(vm.ui.value.loading)
        assertEquals(R.string.err_load, vm.ui.value.error)
    }

    @Test fun flippingWritesWithTheStaffUidAndUpdatesTheSwitch() {
        val fake = FakeMaintenanceSource(enabled = false)
        val vm = MaintenanceViewModel(fake)
        vm.set(true, "staff1")
        assertEquals(listOf(true to "staff1"), fake.writes)
        assertEquals(true, vm.ui.value.enabled)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun failedWriteKeepsTheOldValueWithAGenericError() {
        val fake = FakeMaintenanceSource(enabled = false).apply { writeFailure = IllegalStateException("x") }
        val vm = MaintenanceViewModel(fake)
        vm.set(true, "staff1")
        assertEquals(false, vm.ui.value.enabled)
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertFalse(vm.ui.value.busy)
    }

    @Test fun deniedWriteSaysThereIsNoPermission() {
        val denied = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        val vm = MaintenanceViewModel(FakeMaintenanceSource().apply { writeFailure = denied })
        vm.set(true, "staff1")
        assertEquals(R.string.err_no_permission, vm.ui.value.error)
    }

    @Test fun aSecondFlipWhileBusyIsIgnored() {
        val fake = FakeMaintenanceSource().apply { gate = CompletableDeferred() }
        val vm = MaintenanceViewModel(fake)
        vm.set(true, "staff1")
        assertTrue(vm.ui.value.busy)
        vm.set(false, "staff1")
        fake.gate!!.complete(Unit)
        assertEquals(listOf(true to "staff1"), fake.writes)
        assertEquals(true, vm.ui.value.enabled)
    }
}
