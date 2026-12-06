package app.jarrabt.user

import app.jarrabt.data.NoticeCategory
import app.jarrabt.data.NotificationPrefs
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

private class FakeNoticeSource(var stored: NotificationPrefs = NotificationPrefs()) : NoticeSettingsSource {
    var loadFailure: Exception? = null
    var saveFailure: Exception? = null
    var topicFailure: Exception? = null
    var releaseGate: CompletableDeferred<Unit>? = null
    val saves = mutableListOf<NotificationPrefs>()
    val topicCalls = mutableListOf<NotificationPrefs>()
    val released = mutableListOf<String>()

    override suspend fun load(uid: String): NotificationPrefs { loadFailure?.let { throw it }; return stored }
    override suspend fun save(uid: String, prefs: NotificationPrefs) { saveFailure?.let { throw it }; saves += prefs; stored = prefs }
    override suspend fun applyTopics(prefs: NotificationPrefs) { topicFailure?.let { throw it }; topicCalls += prefs }
    override suspend fun release(uid: String) { releaseGate?.await(); released += uid }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationSettingsViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun readsTheSavedSwitchesOnInit() {
        val vm = NotificationSettingsViewModel("u1", FakeNoticeSource(NotificationPrefs(comments = false)))
        assertTrue(vm.ui.value.loaded)
        assertFalse(vm.ui.value.loading)
        assertFalse(vm.ui.value.prefs.comments)
        assertTrue(vm.ui.value.prefs.events)
    }

    @Test fun failedReadKeepsTheSwitchesUnusableAndRetryRecovers() {
        val fake = FakeNoticeSource().apply { loadFailure = IllegalStateException("x") }
        val vm = NotificationSettingsViewModel("u1", fake)
        assertFalse(vm.ui.value.loaded)
        assertEquals(R.string.err_load, vm.ui.value.error)
        vm.set(NoticeCategory.COMMENTS, false) // ignored: a guessed position must never be saved over the real values
        assertTrue(fake.saves.isEmpty())
        fake.loadFailure = null
        vm.load()
        assertTrue(vm.ui.value.loaded)
        assertNull(vm.ui.value.error)
    }

    @Test fun flippingASwitchSavesAllThreeValuesOnce() {
        val fake = FakeNoticeSource()
        val vm = NotificationSettingsViewModel("u1", fake)
        vm.set(NoticeCategory.COMMENTS, false)
        assertEquals(listOf(NotificationPrefs(comments = false)), fake.saves)
        assertFalse(vm.ui.value.prefs.comments)
        assertFalse(vm.ui.value.busy)
        assertTrue(fake.topicCalls.isEmpty()) // only the events switch touches topics
        vm.set(NoticeCategory.COMMENTS, false) // no change, no write
        assertEquals(1, fake.saves.size)
    }

    @Test fun eventsSwitchAlsoUpdatesTheTopics() {
        val fake = FakeNoticeSource()
        val vm = NotificationSettingsViewModel("u1", fake)
        vm.set(NoticeCategory.EVENTS, false)
        assertEquals(listOf(NotificationPrefs(events = false)), fake.topicCalls)
    }

    @Test fun failedSaveRevertsTheSwitchAndSaysWhy() {
        val fake = FakeNoticeSource().apply { saveFailure = IllegalStateException("offline") }
        val vm = NotificationSettingsViewModel("u1", fake)
        vm.set(NoticeCategory.EXPERIENCES, false)
        assertTrue(vm.ui.value.prefs.experiences)
        assertFalse(vm.ui.value.busy)
        assertEquals(R.string.notif_save_error, vm.ui.value.error)
        assertTrue(fake.topicCalls.isEmpty())
    }

    @Test fun failedTopicUpdateIsNotShownAsAnError() {
        val fake = FakeNoticeSource().apply { topicFailure = IllegalStateException("x") }
        val vm = NotificationSettingsViewModel("u1", fake)
        vm.set(NoticeCategory.EVENTS, false)
        assertFalse(vm.ui.value.prefs.events) // the switch itself was saved
        assertNull(vm.ui.value.error)
    }

    @Test fun signOutWaitsForTheDeviceToBeReleased() {
        val fake = FakeNoticeSource()
        val vm = NotificationSettingsViewModel("u1", fake)
        var signedOut = false
        vm.releaseThen { signedOut = true }
        assertEquals(listOf("u1"), fake.released)
        assertTrue(signedOut)
    }

    @Test fun signOutStillHappensWhenReleasingHangsPastTheTimeLimit() {
        val hang = FakeNoticeSource().apply { releaseGate = CompletableDeferred() } // never opened: simulates an offline write that never completes
        var signedOut = false
        NotificationSettingsViewModel("u1", hang).releaseThen { signedOut = true }
        assertFalse(signedOut)
        dispatcher.scheduler.advanceTimeBy(RELEASE_TIMEOUT_MS + 1)
        dispatcher.scheduler.runCurrent()
        assertTrue(signedOut)
    }

    @Test fun signOutStillHappensWhenReleasingFails() {
        val failing = object : NoticeSettingsSource by FakeNoticeSource() {
            override suspend fun release(uid: String) { throw IllegalStateException("x") }
        }
        var signedOut = false
        NotificationSettingsViewModel("u1", failing).releaseThen { signedOut = true }
        assertTrue(signedOut)
    }
}
