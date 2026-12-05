package app.jarrabt.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class RetryLogicTest {
    @Test fun returnsTheFirstSuccessWithoutRetrying() = runBlocking {
        var calls = 0
        assertEquals("ok", retryLoad(listOf(0L, 0L)) { calls++; "ok" })
        assertEquals(1, calls)
    }

    @Test fun retriesAfterFailuresUntilItSucceeds() = runBlocking {
        var calls = 0
        val r = retryLoad(listOf(0L, 0L, 0L)) { if (++calls < 3) error("offline") else setOf("u1") }
        assertEquals(setOf("u1"), r)
        assertEquals(3, calls)
    }

    @Test fun givesUpWithNullAfterTheLastDelay() = runBlocking {
        var calls = 0
        assertNull(retryLoad<Set<String>>(listOf(0L, 0L)) { calls++; error("offline") })
        assertEquals(3, calls) // first try + one per delay
    }

    @Test fun cancellationIsNotSwallowed() {
        try {
            runBlocking { retryLoad(listOf(0L)) { throw CancellationException("stop") } }
            fail("expected cancellation")
        } catch (e: CancellationException) { /* expected */ }
    }
}
