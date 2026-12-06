package app.jarrabt.admin

import com.google.firebase.firestore.DocumentSnapshot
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

private data class ReviewDecision(val id: String, val decision: String, val reason: String, val seconds: Long, val nanos: Int)

private class FakeReviewSource(var items: List<ReviewItem> = emptyList()) : ReviewQueueSource {
    val loadedKinds = mutableListOf<String?>()
    val decisions = mutableListOf<ReviewDecision>()
    var failLoad = false
    var failDecide = false

    override suspend fun page(kind: String?, after: DocumentSnapshot?, pageSize: Long): ReviewPage {
        loadedKinds += kind
        if (failLoad) throw IllegalStateException("load")
        return ReviewPage(items.filter { kind == null || it.kind == kind }, cursor = null, endReached = true)
    }

    override suspend fun decide(item: ReviewItem, decision: String, reason: String) {
        if (failDecide) throw IllegalStateException("decide")
        decisions += ReviewDecision(item.id, decision, reason, item.queuedAtSeconds, item.queuedAtNanos)
    }
}

private fun comment(id: String, seconds: Long = 0L, nanos: Int = 0, userId: String = "u") = ReviewItem(
    id = "comment_$id", kind = REVIEW_KIND_COMMENT, userId = userId, userName = "U", text = "t", queuedAtSeconds = seconds, queuedAtNanos = nanos,
)

private fun avatar(uid: String) = ReviewItem(id = "avatar_$uid", kind = REVIEW_KIND_AVATAR, userId = uid, userName = "U", photoUrl = "https://x/a.jpg")

@OptIn(ExperimentalCoroutinesApi::class)
class ReviewQueueViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun loadsBothKindsFirst() {
        val fake = FakeReviewSource(listOf(comment("a"), avatar("u1")))
        val vm = ReviewQueueViewModel(fake)
        assertEquals(listOf<String?>(null), fake.loadedKinds)
        assertEquals(listOf("comment_a", "avatar_u1"), vm.ui.value.items.map { it.id })
        assertTrue(vm.ui.value.endReached)
    }

    @Test fun loadFailureShowsTheInlineError() {
        val vm = ReviewQueueViewModel(FakeReviewSource().apply { failLoad = true })
        assertEquals(R.string.err_load, vm.ui.value.error)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun eachFilterLoadsItsOwnKind() {
        val fake = FakeReviewSource(listOf(comment("a"), avatar("u1")))
        val vm = ReviewQueueViewModel(fake)
        vm.select(ReviewFilter.ALL) // same filter: no reload
        vm.select(ReviewFilter.COMMENTS)
        assertEquals(listOf("comment_a"), vm.ui.value.items.map { it.id })
        vm.select(ReviewFilter.AVATARS)
        assertEquals(listOf("avatar_u1"), vm.ui.value.items.map { it.id })
        assertEquals(listOf<String?>(null, "comment", "avatar"), fake.loadedKinds)
    }

    @Test fun keepSendsTheVersionTheModeratorSawAndRemovesTheItem() {
        val fake = FakeReviewSource(listOf(comment("a", seconds = 100L, nanos = 7), comment("b")))
        val vm = ReviewQueueViewModel(fake)
        vm.keep(vm.ui.value.items[0])
        assertEquals(listOf(ReviewDecision("comment_a", "keep", "", 100L, 7)), fake.decisions)
        assertEquals(listOf("comment_b"), vm.ui.value.items.map { it.id })
        assertNull(vm.ui.value.busyId)
    }

    @Test fun removeNeedsAReasonAndTrimsIt() {
        val fake = FakeReviewSource(listOf(comment("a"), avatar("u1")))
        val vm = ReviewQueueViewModel(fake)
        vm.remove(vm.ui.value.items[0], "   ")
        vm.remove(vm.ui.value.items[0], "")
        assertTrue(fake.decisions.isEmpty())
        vm.remove(vm.ui.value.items[0], "  insult ")
        vm.remove(vm.ui.value.items[0], " nudity ")
        assertEquals(
            listOf(ReviewDecision("comment_a", "remove", "insult", 0L, 0), ReviewDecision("avatar_u1", "remove", "nudity", 0L, 0)),
            fake.decisions,
        )
        assertTrue(vm.ui.value.items.isEmpty())
    }

    @Test fun failedDecisionKeepsTheItemAndShowsAnError() {
        val fake = FakeReviewSource(listOf(comment("a"))).apply { failDecide = true }
        val vm = ReviewQueueViewModel(fake)
        vm.keep(vm.ui.value.items[0])
        assertEquals(listOf("comment_a"), vm.ui.value.items.map { it.id })
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertNull(vm.ui.value.busyId)
        assertEquals(listOf<String?>(null), fake.loadedKinds) // a plain failure does not reload
    }

    @Test fun staffOwnContentIsFlaggedAsOwn() {
        assertTrue(ReviewQueueViewModel(FakeReviewSource(), currentUid = { "u" }).isOwn(comment("a", userId = "u")))
        assertFalse(ReviewQueueViewModel(FakeReviewSource(), currentUid = { "other" }).isOwn(comment("a", userId = "u")))
        assertFalse(ReviewQueueViewModel(FakeReviewSource(), currentUid = { null }).isOwn(comment("a", userId = "u")))
    }

    @Test fun everyServerRefusalHasItsOwnMessage() {
        assertEquals(R.string.err_review_changed, reviewErrorFor(CallableFailure.STALE))
        assertEquals(R.string.err_review_done, reviewErrorFor(CallableFailure.NOT_FOUND))
        assertEquals(R.string.err_own_content, reviewErrorFor(CallableFailure.SELF_REVIEW))
        assertEquals(R.string.err_google_only, reviewErrorFor(CallableFailure.GOOGLE_ONLY))
        assertEquals(R.string.err_no_permission, reviewErrorFor(CallableFailure.DENIED))
        assertEquals(R.string.err_save, reviewErrorFor(CallableFailure.OTHER))
    }
}
