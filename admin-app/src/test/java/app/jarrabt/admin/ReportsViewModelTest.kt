package app.jarrabt.admin

import app.jarrabt.data.REPORT_NOTE_BANNED
import app.jarrabt.data.REPORT_NOTE_HIDDEN
import app.jarrabt.data.ReportFilter
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Fake data layer: keeps a call log (in order) and fails the calls it is told to. */
private class FakeReportsSource(var reports: List<Report> = emptyList()) : ReportsSource {
    val calls = mutableListOf<String>()
    val loadedFilters = mutableListOf<ReportFilter>()
    var failLoad = false
    var failResolveStatus: String? = null
    var failRelease = false
    var author: String? = "author1"

    override suspend fun reports(filter: ReportFilter, after: DocumentSnapshot?, pageSize: Long): ReportPage {
        loadedFilters += filter
        if (failLoad) throw IllegalStateException("load")
        return ReportPage(reports, cursor = null, endReached = true)
    }

    override suspend fun target(type: String, id: String) = ReportTarget("preview $id", author, "Author")

    override suspend fun resolve(reportId: String, status: String, note: String) {
        calls += "resolve:$reportId:$status:$note"
        if (status == failResolveStatus) throw IllegalStateException("claimed")
    }

    override suspend fun release(reportId: String) {
        calls += "release:$reportId"
        if (failRelease) throw IllegalStateException("claimed")
    }

    override suspend fun hideTarget(type: String, id: String, reason: String, target: ReportTarget?) {
        calls += "hide:$type:$id"
    }

    override suspend fun setBanned(uid: String, banned: Boolean, reason: String, hideContent: Boolean) {
        calls += "ban:$uid:$banned:$hideContent"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReportsViewModelTest {
    private val r1 = Report("r1", "comment", "c1", "spam", "", "new", 1L)
    private val r2 = Report("r2", "experience", "e1", "abuse", "", "new", 2L)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(fake: FakeReportsSource) = ReportsViewModel(fake) { "me" }

    @Test fun loadsReportsWithTheirTargets() {
        val v = vm(FakeReportsSource(listOf(r1, r2)))
        assertEquals(listOf("r1", "r2"), v.ui.value.items.map { it.report.id })
        assertEquals("preview c1", v.ui.value.items[0].target?.preview)
        assertTrue(v.ui.value.endReached)
        assertEquals(false, v.ui.value.loading)
    }

    @Test fun loadFailureShowsError() {
        val v = vm(FakeReportsSource().apply { failLoad = true })
        assertEquals(R.string.err_load, v.ui.value.error)
        assertEquals(false, v.ui.value.loading)
    }

    @Test fun selectingAnotherFilterReloadsAndSameFilterDoesNot() {
        val fake = FakeReportsSource(listOf(r1))
        val v = vm(fake)
        v.select(ReportFilter.OPEN)
        assertEquals(listOf(ReportFilter.OPEN), fake.loadedFilters)
        v.select(ReportFilter.PROCESSED)
        assertEquals(listOf(ReportFilter.OPEN, ReportFilter.PROCESSED), fake.loadedFilters)
        assertEquals(ReportFilter.PROCESSED, v.ui.value.filter)
    }

    @Test fun closingInTheOpenListRemovesTheReport() {
        val fake = FakeReportsSource(listOf(r1, r2))
        val v = vm(fake)
        v.close(v.ui.value.items[0], "rejected")
        assertEquals(listOf("resolve:r1:rejected:"), fake.calls)
        assertEquals(listOf("r2"), v.ui.value.items.map { it.report.id })
        assertEquals(R.string.rep_done, v.ui.value.info)
        assertNull(v.ui.value.busyId)
    }

    @Test fun claimingKeepsTheReportAndRecordsWhoTookIt() {
        val fake = FakeReportsSource(listOf(r1))
        val v = vm(fake)
        v.claim(v.ui.value.items[0])
        val item = v.ui.value.items.single().report
        assertEquals("in_review", item.status)
        assertEquals("me", item.handledBy)
    }

    // T08
    @Test fun releasingPutsTheReportBackInTheQueueWithNoHolder() {
        val held = r1.copy(status = "in_review", handledBy = "me")
        val fake = FakeReportsSource(listOf(held))
        val v = vm(fake)
        v.release(v.ui.value.items[0])
        assertEquals(listOf("release:r1"), fake.calls)
        val item = v.ui.value.items.single().report // still in «مفتوحة», now waiting for anyone
        assertEquals("new", item.status)
        assertEquals("", item.handledBy)
        assertEquals(R.string.rep_done, v.ui.value.info)
        assertNull(v.ui.value.busyId)
    }

    @Test fun aFailedReleaseKeepsTheReportAsItWasAndShowsAnError() {
        val held = r1.copy(status = "in_review", handledBy = "me")
        val fake = FakeReportsSource(listOf(held)).apply { failRelease = true }
        val v = vm(fake)
        v.release(v.ui.value.items[0])
        assertEquals(R.string.err_save, v.ui.value.error)
        assertEquals("in_review", v.ui.value.items.single().report.status)
        assertEquals("me", v.ui.value.items.single().report.handledBy)
        assertNull(v.ui.value.busyId)
    }

    @Test fun hideTakesTheReportBeforeHidingAndThenResolves() {
        val fake = FakeReportsSource(listOf(r1))
        val v = vm(fake)
        v.hideAndResolve(v.ui.value.items[0])
        assertEquals(
            listOf("resolve:r1:in_review:", "hide:comment:c1", "resolve:r1:resolved:$REPORT_NOTE_HIDDEN"),
            fake.calls,
        )
        assertTrue(v.ui.value.items.isEmpty())
    }

    @Test fun nothingIsHiddenWhenTakingTheReportFails() {
        val fake = FakeReportsSource(listOf(r1)).apply { failResolveStatus = "in_review" }
        val v = vm(fake)
        v.hideAndResolve(v.ui.value.items[0])
        assertEquals(listOf("resolve:r1:in_review:"), fake.calls)
        assertEquals(R.string.err_save, v.ui.value.error)
        assertNull(v.ui.value.busyId)
    }

    @Test fun banTakesTheReportThenBansTheAuthorThenResolves() {
        val fake = FakeReportsSource(listOf(r2))
        val v = vm(fake)
        v.banAndResolve(v.ui.value.items[0], hideContent = true)
        assertEquals(
            listOf("resolve:r2:in_review:", "ban:author1:true:true", "resolve:r2:resolved:$REPORT_NOTE_BANNED"),
            fake.calls,
        )
    }

    @Test fun banWithoutAKnownAuthorDoesNothing() {
        val fake = FakeReportsSource(listOf(r2)).apply { author = null }
        val v = vm(fake)
        v.banAndResolve(v.ui.value.items[0])
        assertTrue(fake.calls.isEmpty())
        assertEquals(R.string.err_save, v.ui.value.error)
    }

    @Test fun myUidComesFromTheInjectedProvider() {
        assertEquals("me", vm(FakeReportsSource()).myUid)
    }
}
