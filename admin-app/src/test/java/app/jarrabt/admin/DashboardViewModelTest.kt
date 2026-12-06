package app.jarrabt.admin

import app.jarrabt.data.DashboardCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeDashboardSource : DashboardSource {
    val counts = mutableMapOf(DashboardCard.PENDING to 4, DashboardCard.REPORTS to 2, DashboardCard.USERS to 90, DashboardCard.EVENTS to 1)
    val failing = mutableSetOf<DashboardCard>()
    var activity: List<AuditEntry> = emptyList()
    var activityFails = false
    val asked = mutableListOf<DashboardCard>()
    var activityCalls = 0

    override suspend fun count(card: DashboardCard, nowMillis: Long): Int {
        asked += card
        if (card in failing) throw IllegalStateException("count")
        return counts.getValue(card)
    }

    override suspend fun recentActivity(limit: Long): List<AuditEntry> {
        activityCalls++
        if (activityFails) throw IllegalStateException("audit")
        return activity
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {
    private val entry = AuditEntry("a1", "u1", "approve", "experiences", "e1", "", 1L)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun startsLoadingWithNothingShown() {
        val ui = DashboardViewModel(FakeDashboardSource()).ui.value
        assertTrue(ui.loading)
        assertTrue(ui.counts.isEmpty())
    }

    @Test fun loadsEveryRequestedCardAndTheActivity() {
        val fake = FakeDashboardSource().apply { activity = listOf(entry) }
        val vm = DashboardViewModel(fake)
        vm.load(listOf(DashboardCard.PENDING, DashboardCard.USERS), withActivity = true)
        val ui = vm.ui.value
        assertEquals(mapOf(DashboardCard.PENDING to 4, DashboardCard.USERS to 90), ui.counts)
        assertEquals(listOf(entry), ui.activity)
        assertTrue(ui.failed.isEmpty())
        assertFalse(ui.activityFailed)
        assertFalse(ui.loading)
    }

    @Test fun onlyTheRequestedCardsAreCounted() {
        val fake = FakeDashboardSource()
        DashboardViewModel(fake).load(listOf(DashboardCard.EVENTS), withActivity = false)
        assertEquals(listOf(DashboardCard.EVENTS), fake.asked)
    }

    @Test fun oneFailingCounterNeverBlanksTheOthers() {
        val fake = FakeDashboardSource().apply { failing += DashboardCard.REPORTS }
        val vm = DashboardViewModel(fake)
        vm.load(listOf(DashboardCard.PENDING, DashboardCard.REPORTS), withActivity = false)
        val ui = vm.ui.value
        assertEquals(mapOf(DashboardCard.PENDING to 4), ui.counts) // the failed one is absent, not zero
        assertEquals(setOf(DashboardCard.REPORTS), ui.failed)
        assertFalse(ui.loading)
    }

    @Test fun withoutAuditPermissionTheActivityIsNotRequested() {
        val fake = FakeDashboardSource()
        val vm = DashboardViewModel(fake)
        vm.load(listOf(DashboardCard.USERS), withActivity = false)
        assertEquals(0, fake.activityCalls)
        assertTrue(vm.ui.value.activity.isEmpty())
        assertFalse(vm.ui.value.activityFailed)
    }

    @Test fun failedActivityIsFlaggedAndCountsStillShow() {
        val fake = FakeDashboardSource().apply { activityFails = true }
        val vm = DashboardViewModel(fake)
        vm.load(listOf(DashboardCard.USERS), withActivity = true)
        assertTrue(vm.ui.value.activityFailed)
        assertEquals(mapOf(DashboardCard.USERS to 90), vm.ui.value.counts)
    }

    @Test fun reloadingReplacesTheEarlierResultAndClearsFailures() {
        val fake = FakeDashboardSource().apply { failing += DashboardCard.USERS }
        val vm = DashboardViewModel(fake)
        vm.load(listOf(DashboardCard.USERS), withActivity = false)
        assertEquals(setOf(DashboardCard.USERS), vm.ui.value.failed)
        fake.failing.clear()
        vm.load(listOf(DashboardCard.USERS), withActivity = false)
        assertTrue(vm.ui.value.failed.isEmpty())
        assertEquals(mapOf(DashboardCard.USERS to 90), vm.ui.value.counts)
    }
}
