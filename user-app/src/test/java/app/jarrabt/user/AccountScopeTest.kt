package app.jarrabt.user

import androidx.lifecycle.ViewModel
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountScopeTest {
    private class Probe : ViewModel() { var cleared = false; override fun onCleared() { cleared = true } }

    @Test fun theSameAccountKeepsItsStore() {
        val scopes = AccountScopeViewModel()
        assertSame(scopes.storeFor("u1"), scopes.storeFor("u1"))
    }

    @Test fun anotherAccountGetsAFreshStoreAndTheOldOneIsCleared() {
        val scopes = AccountScopeViewModel()
        val probe = Probe()
        scopes.storeFor("u1").put("k", probe)
        val second = scopes.storeFor("u2")
        assertTrue(probe.cleared)
        assertTrue(second.get("k") == null)
    }

    @Test fun clearingTheScopesClearsTheCurrentStore() {
        val scopes = AccountScopeViewModel()
        val probe = Probe()
        scopes.storeFor("u1").put("k", probe)
        scopes.onCleared()
        assertTrue(probe.cleared)
    }
}
