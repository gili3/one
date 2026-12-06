package app.jarrabt.admin

import app.jarrabt.data.Experience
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

private data class Decision(val id: String, val decision: String, val reason: String, val seconds: Long, val nanos: Int)

private class FakeModerationSource(var items: List<Experience> = emptyList()) : ModerationSource {
    val loadedStatuses = mutableListOf<String>()
    val decisions = mutableListOf<Decision>()
    var failLoad = false
    var failDecide = false

    override suspend fun byStatus(status: String, after: DocumentSnapshot?, pageSize: Long): ExperiencePage {
        loadedStatuses += status
        if (failLoad) throw IllegalStateException("load")
        return ExperiencePage(items, cursor = null, endReached = true)
    }

    override suspend fun decide(experienceId: String, decision: String, reason: String, updatedAtSeconds: Long, updatedAtNanos: Int) {
        if (failDecide) throw IllegalStateException("decide")
        decisions += Decision(experienceId, decision, reason, updatedAtSeconds, updatedAtNanos)
    }
}

private fun exp(id: String, seconds: Long = 0L, nanos: Int = 0) = Experience(
    id = id, userId = "u", userName = "U", placeId = "p", placeName = "P", lat = 0.0, lng = 0.0, text = "t",
    photos = emptyList(), videos = emptyList(), rating = 4, visitDateMillis = 0L, status = "pending",
    likeCount = 0, commentCount = 0, createdAtMillis = 0L, updatedAtSeconds = seconds, updatedAtNanos = nanos,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ModerationViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun loadsThePendingQueueFirst() {
        val fake = FakeModerationSource(listOf(exp("a"), exp("b")))
        val vm = ModerationViewModel(fake)
        assertEquals(listOf("pending"), fake.loadedStatuses)
        assertEquals(listOf("a", "b"), vm.ui.value.items.map { it.id })
        assertTrue(vm.ui.value.endReached)
    }

    @Test fun loadFailureShowsError() {
        val vm = ModerationViewModel(FakeModerationSource().apply { failLoad = true })
        assertEquals(R.string.err_load, vm.ui.value.error)
        assertEquals(false, vm.ui.value.loading)
    }

    @Test fun eachFilterLoadsItsOwnStatus() {
        val fake = FakeModerationSource()
        val vm = ModerationViewModel(fake)
        vm.select(ModerationFilter.PENDING) // same filter: no reload
        vm.select(ModerationFilter.PUBLISHED)
        vm.select(ModerationFilter.REJECTED)
        vm.select(ModerationFilter.HIDDEN)
        assertEquals(listOf("pending", "approved", "rejected", "hidden"), fake.loadedStatuses)
    }

    @Test fun approvalSendsTheVersionTheModeratorSawAndRemovesTheItem() {
        val fake = FakeModerationSource(listOf(exp("a", seconds = 100L, nanos = 7), exp("b")))
        val vm = ModerationViewModel(fake)
        vm.approve(vm.ui.value.items[0])
        assertEquals(listOf(Decision("a", "approved", "", 100L, 7)), fake.decisions)
        assertEquals(listOf("b"), vm.ui.value.items.map { it.id })
        assertNull(vm.ui.value.busyId)
    }

    @Test fun rejectAndHideNeedAReasonAndTrimIt() {
        val fake = FakeModerationSource(listOf(exp("a"), exp("b")))
        val vm = ModerationViewModel(fake)
        vm.reject(vm.ui.value.items[0], "   ")
        vm.hide(vm.ui.value.items[0], "")
        assertTrue(fake.decisions.isEmpty())
        vm.reject(vm.ui.value.items[0], "  off topic ")
        vm.hide(vm.ui.value.items[0], " abuse ")
        assertEquals(
            listOf(Decision("a", "rejected", "off topic", 0L, 0), Decision("b", "hidden", "abuse", 0L, 0)),
            fake.decisions,
        )
    }

    @Test fun republishApprovesAgain() {
        val fake = FakeModerationSource(listOf(exp("a")))
        val vm = ModerationViewModel(fake)
        vm.republish(vm.ui.value.items[0])
        assertEquals("approved", fake.decisions.single().decision)
    }

    @Test fun failedDecisionKeepsTheItemAndShowsAnError() {
        val fake = FakeModerationSource(listOf(exp("a"))).apply { failDecide = true }
        val vm = ModerationViewModel(fake)
        vm.approve(vm.ui.value.items[0])
        assertEquals(listOf("a"), vm.ui.value.items.map { it.id })
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertNull(vm.ui.value.busyId)
        assertEquals(listOf("pending"), fake.loadedStatuses) // a plain failure does not reload
    }

    @Test fun staffOwnExperienceIsFlaggedAsOwn() {
        val vm = ModerationViewModel(FakeModerationSource(), currentUid = { "u" })
        assertTrue(vm.isOwn(exp("a"))) // exp() is authored by "u"
        assertEquals(false, ModerationViewModel(FakeModerationSource(), currentUid = { "other" }).isOwn(exp("a")))
        assertEquals(false, ModerationViewModel(FakeModerationSource(), currentUid = { null }).isOwn(exp("a")))
    }
}
