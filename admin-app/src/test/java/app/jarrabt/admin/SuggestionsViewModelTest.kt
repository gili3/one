package app.jarrabt.admin

import app.jarrabt.data.PlaceSuggestion
import app.jarrabt.data.Taxon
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

private data class Review(val id: String, val decision: String, val reason: String)

private class FakeSuggestionsSource(var items: List<PlaceSuggestion> = emptyList()) : SuggestionsSource {
    val loadedStatuses = mutableListOf<String>()
    val reviews = mutableListOf<Review>()
    var failLoad = false
    var failDecide = false
    var failTaxa = false

    override suspend fun byStatus(status: String): List<PlaceSuggestion> {
        loadedStatuses += status
        if (failLoad) throw IllegalStateException("load")
        return items
    }

    override suspend fun decide(id: String, decision: String, reason: String): String? {
        if (failDecide) throw IllegalStateException("decide")
        reviews += Review(id, decision, reason)
        return if (decision == "approved") "place-$id" else null
    }

    override suspend fun taxa(collection: String): List<Taxon> {
        if (failTaxa) throw IllegalStateException("taxa")
        return listOf(Taxon(id = "c1", name = "$collection-one", active = true, order = 0))
    }
}

private fun suggestion(id: String) = PlaceSuggestion(
    id = id, userId = "u", userName = "U", name = "Place $id", categoryId = "c1", cityId = "c1",
    address = "", phone = "", description = "", lat = 15.5, lng = 32.5, status = "pending",
)

@OptIn(ExperimentalCoroutinesApi::class)
class SuggestionsViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun loadsPendingFirstWithDisplayNames() {
        val fake = FakeSuggestionsSource(listOf(suggestion("a"), suggestion("b")))
        val vm = SuggestionsViewModel(fake)
        assertEquals(listOf("pending"), fake.loadedStatuses)
        assertEquals(listOf("a", "b"), vm.ui.value.items.map { it.id })
        assertEquals(mapOf("c1" to "categories-one"), vm.ui.value.categoryNames)
        assertEquals(mapOf("c1" to "cities-one"), vm.ui.value.cityNames)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun loadFailureShowsError() {
        val vm = SuggestionsViewModel(FakeSuggestionsSource().apply { failLoad = true })
        assertEquals(R.string.err_load, vm.ui.value.error)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun nameLookupFailureDoesNotHideTheQueue() {
        val vm = SuggestionsViewModel(FakeSuggestionsSource(listOf(suggestion("a"))).apply { failTaxa = true })
        assertEquals(listOf("a"), vm.ui.value.items.map { it.id })
        assertNull(vm.ui.value.error)
        assertTrue(vm.ui.value.categoryNames.isEmpty())
    }

    @Test fun eachFilterLoadsItsOwnStatus() {
        val fake = FakeSuggestionsSource()
        val vm = SuggestionsViewModel(fake)
        vm.select(SuggestionFilter.PENDING) // same filter: no reload
        vm.select(SuggestionFilter.APPROVED)
        vm.select(SuggestionFilter.REJECTED)
        assertEquals(listOf("pending", "approved", "rejected"), fake.loadedStatuses)
    }

    @Test fun approvalRemovesTheItemAndCountsIt() {
        val fake = FakeSuggestionsSource(listOf(suggestion("a"), suggestion("b")))
        val vm = SuggestionsViewModel(fake)
        vm.approve(vm.ui.value.items[0])
        assertEquals(listOf(Review("a", "approved", "")), fake.reviews)
        assertEquals(listOf("b"), vm.ui.value.items.map { it.id })
        assertEquals(1, vm.ui.value.approvedCount)
        assertNull(vm.ui.value.busyId)
    }

    @Test fun rejectionNeedsAReasonAndTrimsIt() {
        val fake = FakeSuggestionsSource(listOf(suggestion("a")))
        val vm = SuggestionsViewModel(fake)
        vm.reject(vm.ui.value.items[0], "   ")
        assertTrue(fake.reviews.isEmpty())
        vm.reject(vm.ui.value.items[0], "  duplicate  ")
        assertEquals(listOf(Review("a", "rejected", "duplicate")), fake.reviews)
        assertEquals(0, vm.ui.value.approvedCount)
        assertTrue(vm.ui.value.items.isEmpty())
    }

    @Test fun failedDecisionKeepsTheItemAndShowsSaveError() {
        val fake = FakeSuggestionsSource(listOf(suggestion("a"))).apply { failDecide = true }
        val vm = SuggestionsViewModel(fake)
        vm.approve(vm.ui.value.items[0])
        assertEquals(listOf("a"), vm.ui.value.items.map { it.id })
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertNull(vm.ui.value.busyId)
        assertEquals(1, fake.loadedStatuses.size) // an unknown failure does not reload
    }

    @Test fun decisionErrorMapping() {
        assertEquals(DecisionError(R.string.err_no_permission, false), decisionError(CallableFailure.DENIED))
        assertEquals(DecisionError(R.string.err_no_permission, false), decisionError(CallableFailure.SELF_REVIEW))
        assertEquals(DecisionError(R.string.sugr_err_state, true), decisionError(CallableFailure.PRECONDITION))
        assertEquals(DecisionError(R.string.sugr_err_state, true), decisionError(CallableFailure.REPORT_CLAIMED))
        assertEquals(DecisionError(R.string.sugr_err_state, true), decisionError(CallableFailure.REPORT_HANDLED))
        assertEquals(DecisionError(R.string.err_save, false), decisionError(CallableFailure.OTHER))
        assertEquals(DecisionError(R.string.err_save, false), decisionError(CallableFailure.NOT_FOUND))
        assertEquals(DecisionError(R.string.err_save, false), decisionError(CallableFailure.STALE))
    }
}
