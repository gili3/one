package app.jarrabt.auth

import android.content.Context
import com.google.firebase.FirebaseNetworkException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private class FakeAuthSource : AuthSource {
    override val state = MutableStateFlow<AuthState>(AuthState.SignedOut)
    val calls = mutableListOf<String>()
    var failure: Exception? = null
    var stateAfterRefresh: AuthState? = null
    var profile = Profile("Ali", "bio", "url")

    private fun record(call: String) {
        calls += call
        failure?.let { throw it }
    }

    override suspend fun signInEmail(email: String, password: String) = record("signIn:$email")
    override suspend fun signUpEmail(name: String, email: String, password: String) = record("signUp:$name:$email")
    override suspend fun signInGoogle(context: Context) = record("google")
    override suspend fun signInGuest() = record("guest")
    override suspend fun sendReset(email: String) = record("reset:$email")
    override suspend fun resendVerification() = record("resend")
    override suspend fun refresh() {
        record("refresh")
        stateAfterRefresh?.let { state.value = it }
    }
    override fun signOut() { calls += "signOut" }
    override suspend fun deleteAccount() = record("delete")
    override suspend fun loadProfile(uid: String): Profile { record("load:$uid"); return profile }
    override suspend fun saveProfile(uid: String, name: String, bio: String) = record("save:$uid:$name:$bio")
}

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private val emailRegex = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")
    private fun vm(fake: FakeAuthSource) = AuthViewModel(fake) { emailRegex.matches(it.trim()) }

    @Test fun signInNeedsEmailAndPasswordBeforeAnyCall() {
        val fake = FakeAuthSource()
        val v = vm(fake)
        v.signIn("  ", "x")
        assertEquals(R.string.err_empty, v.ui.value.error)
        v.signIn("a@b.com", "")
        assertEquals(R.string.err_empty, v.ui.value.error)
        v.signIn("not-an-email", "x")
        assertEquals(R.string.err_email, v.ui.value.error)
        assertTrue(fake.calls.isEmpty())
    }

    @Test fun validSignInCallsTheRepositoryAndEndsIdle() {
        val fake = FakeAuthSource()
        val v = vm(fake)
        v.signIn("a@b.com", "secret")
        assertEquals(listOf("signIn:a@b.com"), fake.calls)
        assertEquals(AuthUi(), v.ui.value)
    }

    @Test fun signUpValidatesEachFieldInOrder() {
        val fake = FakeAuthSource()
        val v = vm(fake)
        v.signUp("", "a@b.com", "secret1")
        assertEquals(R.string.err_empty, v.ui.value.error)
        v.signUp("x".repeat(51), "a@b.com", "secret1")
        assertEquals(R.string.err_name_len, v.ui.value.error)
        v.signUp("Ali", "bad", "secret1")
        assertEquals(R.string.err_email, v.ui.value.error)
        v.signUp("Ali", "a@b.com", "12345")
        assertEquals(R.string.err_weak, v.ui.value.error)
        assertTrue(fake.calls.isEmpty())
        v.signUp("Ali", "a@b.com", "123456")
        assertEquals(listOf("signUp:Ali:a@b.com"), fake.calls)
        assertNull(v.ui.value.error)
    }

    @Test fun repositoryFailuresAreMappedToMessages() {
        val fake = FakeAuthSource().apply { failure = FirebaseNetworkException("offline") }
        val v = vm(fake)
        v.guest()
        assertEquals(R.string.err_network, v.ui.value.error)
        assertEquals(false, v.ui.value.busy)
        fake.failure = IllegalStateException("boom")
        v.guest()
        assertEquals(R.string.err_generic, v.ui.value.error)
    }

    @Test fun passwordResetChecksTheEmailThenReportsSuccess() {
        val fake = FakeAuthSource()
        val v = vm(fake)
        v.resetPassword("nope")
        assertEquals(R.string.err_email, v.ui.value.error)
        assertTrue(fake.calls.isEmpty())
        v.resetPassword("a@b.com")
        assertEquals(R.string.info_reset_sent, v.ui.value.info)
        assertNull(v.ui.value.error)
    }

    @Test fun checkVerifiedFailsWhileStillWaitingForVerification() {
        val fake = FakeAuthSource().apply { stateAfterRefresh = AuthState.NeedsVerification("a@b.com") }
        val v = vm(fake)
        v.checkVerified()
        assertEquals(R.string.err_not_verified_yet, v.ui.value.error)
        fake.stateAfterRefresh = AuthState.SignedIn("u", "a@b.com", "Ali", false, false, null, emptyList())
        v.checkVerified()
        assertNull(v.ui.value.error)
    }

    @Test fun saveProfileValidatesLengthsAndUpdatesTheShownProfile() {
        val fake = FakeAuthSource()
        val v = vm(fake)
        v.saveProfile("u1", "   ", "bio")
        assertEquals(R.string.err_name_len, v.ui.value.error)
        v.saveProfile("u1", "Ali", "b".repeat(301))
        assertEquals(R.string.err_bio_len, v.ui.value.error)
        assertTrue(fake.calls.isEmpty())
        v.saveProfile("u1", "  Ali  ", "  hi  ")
        assertEquals(R.string.info_saved, v.ui.value.info)
        assertEquals("Ali", v.profile.value?.displayName)
        assertEquals("hi", v.profile.value?.bio)
    }

    @Test fun failedSaveLeavesTheShownProfileUntouched() {
        val fake = FakeAuthSource().apply { failure = IllegalStateException("x") }
        val v = vm(fake)
        v.saveProfile("u1", "Ali", "hi")
        assertNull(v.profile.value)
        assertEquals(R.string.err_generic, v.ui.value.error)
    }

    @Test fun profileLoadsAndFailsQuietly() {
        val fake = FakeAuthSource()
        val v = vm(fake)
        v.setPhotoUrl("ignored") // nothing loaded yet
        assertNull(v.profile.value)
        v.loadProfile("u1")
        assertEquals("Ali", v.profile.value?.displayName)
        v.setPhotoUrl("new")
        assertEquals("new", v.profile.value?.photoUrl)
        fake.failure = IllegalStateException("x")
        v.loadProfile("u1") // keeps what it had
        assertEquals("new", v.profile.value?.photoUrl)
        assertNull(v.ui.value.error)
    }

    @Test fun clearMessagesResetsTheUi() {
        val v = vm(FakeAuthSource())
        v.signIn("", "")
        v.clearMessages()
        assertEquals(AuthUi(), v.ui.value)
    }
}
