package app.jarrabt.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthLogicTest {
    @Test fun anonymousUserIsAGuestWhateverElseIsSet() {
        assertEquals(UserKind.GUEST, userKind(isAnonymous = true, usesPassword = false, emailVerified = false))
        assertEquals(UserKind.GUEST, userKind(isAnonymous = true, usesPassword = true, emailVerified = true))
    }

    @Test fun passwordAccountNeedsVerificationUntilConfirmed() {
        assertEquals(UserKind.NEEDS_VERIFICATION, userKind(false, usesPassword = true, emailVerified = false))
        assertEquals(UserKind.VERIFIED, userKind(false, usesPassword = true, emailVerified = true))
    }

    @Test fun otherProvidersAreVerifiedWithoutTheEmailFlag() {
        assertEquals(UserKind.VERIFIED, userKind(false, usesPassword = false, emailVerified = false))
    }

    @Test fun staffClaimsAreReadAsTheServerSetsThem() {
        val c = staffClaims(mapOf("admin" to true, "superAdmin" to true, "role" to "admin", "perms" to listOf("places.write", "users.ban")))
        assertEquals(StaffClaims(true, true, "admin", listOf("places.write", "users.ban")), c)
    }

    @Test fun noClaimsMeansNoStaffAccess() {
        assertEquals(StaffClaims(false, false, null, emptyList()), staffClaims(emptyMap()))
    }

    @Test fun superAdminFlagAloneGrantsNothing() {
        val c = staffClaims(mapOf("superAdmin" to true, "role" to 5, "perms" to listOf("a")))
        assertFalse(c.admin)
        assertFalse(c.superAdmin)
        assertEquals(null, c.role) // not a string
        assertEquals(listOf("a"), c.perms)
    }

    @Test fun adminMustBeExactlyTrue() {
        assertFalse(staffClaims(mapOf("admin" to "true")).admin)
        assertFalse(staffClaims(mapOf("admin" to 1)).admin)
    }

    @Test fun permsIgnoreNonStringEntriesAndNonLists() {
        assertEquals(listOf("a", "b"), staffClaims(mapOf("perms" to listOf("a", 1, null, "b"))).perms)
        assertTrue(staffClaims(mapOf("perms" to "a")).perms.isEmpty())
    }

    @Test fun shownNamePrefersProfileThenEmailThenGeneric() {
        assertEquals("Sara", shownName("Sara", "x@y.com"))
        assertEquals("x", shownName(null, "x@y.com"))
        assertEquals(DEFAULT_NAME, shownName(null, null))
    }

    @Test fun newUserDocNameUsesTheSignUpNameFirst() {
        assertEquals("Typed", newUserDocName("  Typed ", "Google Name", "x@y.com"))
        assertEquals("Google Name", newUserDocName(null, "Google Name", "x@y.com"))
    }

    @Test fun newUserDocNameIsCappedAndNeverBlank() {
        assertEquals(50, newUserDocName("a".repeat(80), null, null).length)
        assertEquals(DEFAULT_NAME, newUserDocName("   ", null, null))
    }

    @Test fun deadSessionsEndTheSession() {
        assertTrue(endsSession(FirebaseAuthInvalidUserException("ERROR_USER_DISABLED", "disabled")))
        assertTrue(endsSession(FirebaseAuthInvalidUserException("ERROR_USER_TOKEN_EXPIRED", "expired")))
        assertTrue(endsSession(FirebaseAuthInvalidCredentialsException("ERROR_INVALID_CREDENTIAL", "revoked")))
    }

    @Test fun passingProblemsKeepTheSession() {
        assertFalse(endsSession(null)) // renewal worked
        assertFalse(endsSession(FirebaseNetworkException("offline")))
        assertFalse(endsSession(IllegalStateException("x")))
    }
}
