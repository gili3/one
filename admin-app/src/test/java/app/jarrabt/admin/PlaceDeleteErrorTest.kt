package app.jarrabt.admin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** T07: a refused place deletion names its reason; permission, missing place and unknown failures each get their own message. */
class PlaceDeleteErrorTest {
    @Test fun refusalsNameTheirReason() {
        assertEquals(R.string.err_place_has_experiences, placeDeleteError(CallableFailure.PLACE_HAS_EXPERIENCES))
        assertEquals(R.string.err_place_has_events, placeDeleteError(CallableFailure.PLACE_HAS_EVENTS))
        assertNotEquals(placeDeleteError(CallableFailure.PLACE_HAS_EXPERIENCES), placeDeleteError(CallableFailure.PLACE_HAS_EVENTS))
    }

    @Test fun permissionAndMissingPlaceHaveTheirOwnMessage() {
        assertEquals(R.string.err_no_permission, placeDeleteError(CallableFailure.DENIED))
        assertEquals(R.string.err_place_gone, placeDeleteError(CallableFailure.NOT_FOUND))
    }

    @Test fun anythingElseIsTheGenericDeleteError() {
        for (f in listOf(CallableFailure.OTHER, CallableFailure.PRECONDITION, CallableFailure.STALE)) {
            assertEquals(R.string.err_delete_place, placeDeleteError(f))
        }
    }
}
