package app.jarrabt.admin

import app.jarrabt.data.VersionPolicy
import app.jarrabt.data.VersionsSource
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private class FakeVersionsSource(var min: Long = 0) : VersionsSource {
    var readFailure: Exception? = null
    var writeFailure: Exception? = null
    val writes = mutableListOf<Pair<Long, String>>()

    override suspend fun versions(): VersionPolicy {
        readFailure?.let { throw it }
        return VersionPolicy(min)
    }

    override suspend fun setMinUserVersion(code: Long, staffUid: String) {
        writeFailure?.let { throw it }
        writes += code to staffUid
        min = code
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class VersionsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun readsTheCurrentMinimumOnInit() {
        val vm = VersionsViewModel(FakeVersionsSource(min = 12))
        assertEquals(12L, vm.ui.value.current)
        assertEquals("12", vm.ui.value.input)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun failedReadLeavesTheValueUnknownAndSavingDoesNothing() {
        val fake = FakeVersionsSource().apply { readFailure = IllegalStateException("x") }
        val vm = VersionsViewModel(fake)
        assertNull(vm.ui.value.current)
        assertEquals(R.string.err_load, vm.ui.value.error)
        vm.onInput("5"); vm.save("staff1")
        assertEquals(emptyList<Pair<Long, String>>(), fake.writes)
    }

    @Test fun invalidInputIsRejectedWithoutWriting() {
        val fake = FakeVersionsSource(min = 3)
        val vm = VersionsViewModel(fake)
        for (bad in listOf("", "abc", "-1", "1.5", "2100000001")) {
            vm.onInput(bad); vm.save("staff1")
            assertEquals(R.string.sys_version_invalid, vm.ui.value.error)
        }
        assertEquals(emptyList<Pair<Long, String>>(), fake.writes)
    }

    @Test fun raisingWaitsForConfirmationThenWritesWithTheStaffUid() {
        val fake = FakeVersionsSource(min = 3)
        val vm = VersionsViewModel(fake)
        vm.onInput("10"); vm.save("staff1")
        assertEquals(10L, vm.ui.value.pendingConfirm)
        assertEquals(emptyList<Pair<Long, String>>(), fake.writes) // nothing written before the admin confirms
        vm.confirm("staff1")
        assertEquals(listOf(10L to "staff1"), fake.writes)
        assertEquals(10L, vm.ui.value.current)
        assertNull(vm.ui.value.pendingConfirm)
    }

    @Test fun cancellingTheConfirmationWritesNothing() {
        val fake = FakeVersionsSource(min = 3)
        val vm = VersionsViewModel(fake)
        vm.onInput("10"); vm.save("staff1"); vm.cancelConfirm()
        assertNull(vm.ui.value.pendingConfirm)
        assertEquals(emptyList<Pair<Long, String>>(), fake.writes)
        assertEquals(3L, vm.ui.value.current)
    }

    @Test fun loweringOrClearingTheMinimumIsSavedWithoutConfirmation() {
        val fake = FakeVersionsSource(min = 10)
        val vm = VersionsViewModel(fake)
        vm.onInput("4"); vm.save("staff1")
        assertEquals(listOf(4L to "staff1"), fake.writes)
        vm.onInput("0"); vm.save("staff1")
        assertEquals(0L, vm.ui.value.current) // 0 = every version may run
    }

    @Test fun savingTheSameValueDoesNothing() {
        val fake = FakeVersionsSource(min = 7)
        val vm = VersionsViewModel(fake)
        vm.save("staff1")
        assertEquals(emptyList<Pair<Long, String>>(), fake.writes)
    }

    @Test fun failedWriteKeepsTheOldValueAndShowsTheReason() {
        val fake = FakeVersionsSource(min = 3).apply {
            writeFailure = FirebaseFirestoreException("denied", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        }
        val vm = VersionsViewModel(fake)
        vm.onInput("2"); vm.save("staff1")
        assertEquals(3L, vm.ui.value.current)
        assertEquals(R.string.err_no_permission, vm.ui.value.error)
        fake.writeFailure = IllegalStateException("net")
        vm.save("staff1")
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertFalse(vm.ui.value.busy)
    }
}
