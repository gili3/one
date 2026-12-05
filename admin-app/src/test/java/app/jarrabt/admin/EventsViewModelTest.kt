package app.jarrabt.admin

import app.jarrabt.data.Event
import app.jarrabt.data.EventDraft
import app.jarrabt.data.EventError
import app.jarrabt.data.EventsSource
import app.jarrabt.data.Place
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

private class FakeEventsSource(var events: List<Event> = emptyList()) : EventsSource {
    var cities: List<Taxon> = emptyList()
    var failEvents = false
    var failCities = false
    var failPlaces = false
    var failDelete = false
    var eventLoads = 0
    val deleted = mutableListOf<Event>()

    override suspend fun events(): List<Event> {
        eventLoads++
        if (failEvents) throw IllegalStateException("events")
        return events
    }

    override suspend fun cities(): List<Taxon> {
        if (failCities) throw IllegalStateException("cities")
        return cities
    }

    override suspend fun places(): List<Place> {
        if (failPlaces) throw IllegalStateException("places")
        return emptyList()
    }

    override suspend fun save(uid: String, draft: EventDraft, newCover: ByteArray?) = Unit

    override suspend fun delete(event: Event) {
        if (failDelete) throw IllegalStateException("delete")
        deleted += event
        events = events - event
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class EventsViewModelTest {
    private val event = Event("e1", "Fair", "", "c1", "", "", "Park", 1_000L, null, "", "published")
    private val khartoum = Taxon("c1", "الخرطوم", active = true, order = 0)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun reloadFillsEventsAndCities() {
        val vm = EventsViewModel(FakeEventsSource(listOf(event)).apply { cities = listOf(khartoum) })
        vm.reload()
        assertEquals(listOf(event), vm.ui.value.events)
        assertEquals(listOf(khartoum), vm.ui.value.cities)
        assertFalse(vm.ui.value.loading)
        assertNull(vm.ui.value.error)
    }

    @Test fun failedEventsLoadIsAnError() {
        val vm = EventsViewModel(FakeEventsSource().apply { failEvents = true })
        vm.reload()
        assertEquals(R.string.err_load, vm.ui.value.error)
        assertFalse(vm.ui.value.loading)
    }

    @Test fun citiesAndPlacesAreBestEffort() {
        val vm = EventsViewModel(FakeEventsSource(listOf(event)).apply { failCities = true; failPlaces = true })
        vm.reload()
        assertEquals(listOf(event), vm.ui.value.events) // events still show
        assertTrue(vm.ui.value.cities.isEmpty())
        assertNull(vm.ui.value.error)
    }

    @Test fun deleteCallsTheSourceThenReloadsAndReportsDone() {
        val fake = FakeEventsSource(listOf(event))
        val vm = EventsViewModel(fake)
        var done = false
        vm.delete(event) { done = true }
        assertEquals(listOf(event), fake.deleted)
        assertEquals(1, fake.eventLoads)
        assertTrue(vm.ui.value.events.isEmpty())
        assertEquals(R.string.ev_deleted, vm.ui.value.info)
        assertFalse(vm.ui.value.busy)
        assertTrue(done)
    }

    @Test fun failedDeleteKeepsTheEventAndDoesNotCallDone() {
        val fake = FakeEventsSource(listOf(event)).apply { failDelete = true }
        val vm = EventsViewModel(fake)
        var done = false
        vm.delete(event) { done = true }
        assertTrue(fake.deleted.isEmpty())
        assertEquals(0, fake.eventLoads)
        assertEquals(R.string.err_save, vm.ui.value.error)
        assertFalse(vm.ui.value.busy)
        assertFalse(done)
    }

    @Test fun clearMessagesRemovesErrorAndInfo() {
        val vm = EventsViewModel(FakeEventsSource(listOf(event)).apply { failDelete = true })
        vm.delete(event) {}
        vm.clearMessages()
        assertNull(vm.ui.value.error)
        assertNull(vm.ui.value.info)
    }

    @Test fun everyValidationProblemHasItsOwnMessage() {
        assertEquals(R.string.ev_err_title, eventErrorRes(EventError.TITLE))
        assertEquals(R.string.ev_err_description, eventErrorRes(EventError.DESCRIPTION))
        assertEquals(R.string.ev_err_city, eventErrorRes(EventError.CITY))
        assertEquals(R.string.ev_err_location, eventErrorRes(EventError.LOCATION))
        assertEquals(R.string.ev_err_start, eventErrorRes(EventError.START))
        assertEquals(R.string.ev_err_end_before_start, eventErrorRes(EventError.END_BEFORE_START))
        assertEquals(R.string.err_save, eventErrorRes(EventError.STATUS))
    }
}
