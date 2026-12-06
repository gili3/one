package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun row(uid: String, banned: Boolean = false, staff: Boolean = false, name: String = "", email: String? = null) = UserRow(
    uid = uid, displayName = name, photoUrl = "", email = email, banned = banned, inconsistent = false, staff = staff, createdAtMillis = null,
)

class UsersLogicTest {
    @Test fun emailShapeMatchesTheServer() {
        assertTrue(looksLikeEmail("ali@example.com"))
        assertTrue(looksLikeEmail("  ali@example.com "))
        for (bad in listOf("", "ali", "a@b", "@x.com", "a b@x.com", "a@@x.com", "a@" + "x".repeat(200) + ".com")) assertFalse(bad, looksLikeEmail(bad))
    }

    @Test fun titleFallsBackToEmailThenUid() {
        assertEquals("علي", userTitle(row("u1", name = "علي", email = "a@b.co")))
        assertEquals("a@b.co", userTitle(row("u1", email = "a@b.co")))
        assertEquals("u1", userTitle(row("u1")))
        assertEquals("u1", userTitle(row("u1", name = "  ")))
    }

    @Test fun staffAndOneselfCannotBeBanned() {
        assertTrue(canBanUser(row("u1"), selfUid = "me", permitted = true))
        assertFalse(canBanUser(row("u1", staff = true), "me", true))
        assertFalse(canBanUser(row("me"), "me", true))
        assertFalse(canBanUser(row("u1"), "me", permitted = false))
        assertTrue(canBanUser(row("u1"), selfUid = null, permitted = true))
    }

    @Test fun parsesARow() {
        val r = parseUserRow(
            mapOf("uid" to "u1", "displayName" to "علي", "photoUrl" to "https://x/p.jpg", "email" to "a@b.co", "banned" to true, "inconsistent" to true, "staff" to false, "createdAtMillis" to 1000.0),
        )
        assertEquals(UserRow("u1", "علي", "https://x/p.jpg", "a@b.co", banned = true, inconsistent = true, staff = false, createdAtMillis = 1000L), r)
    }

    @Test fun aRowWithoutUidOrOfTheWrongShapeIsDropped() {
        assertNull(parseUserRow(mapOf("displayName" to "x")))
        assertNull(parseUserRow(mapOf("uid" to "  ")))
        assertNull(parseUserRow("x"))
        assertNull(parseUserRow(null))
    }

    @Test fun missingOrBlankEmailIsNull() {
        assertNull(parseUserRow(mapOf("uid" to "u", "email" to ""))!!.email)
        assertNull(parseUserRow(mapOf("uid" to "u"))!!.email)
    }

    @Test fun parsesAPageAndItsCursor() {
        val page = parseUserPage(
            mapOf(
                "rows" to listOf(mapOf("uid" to "u1"), mapOf("nouid" to 1), mapOf("uid" to "u2")),
                "cursor" to mapOf("seconds" to 1700000000L, "nanos" to 5, "uid" to "u2"),
            ),
        )
        assertEquals(listOf("u1", "u2"), page.rows.map { it.uid })
        assertEquals(UserCursor(1700000000L, 5, "u2"), page.cursor)
    }

    @Test fun noCursorMeansTheLastPage() {
        assertNull(parseUserPage(mapOf("rows" to emptyList<Any>(), "cursor" to null)).cursor)
        assertNull(parseUserPage(mapOf("rows" to emptyList<Any>(), "cursor" to mapOf("seconds" to 1))).cursor) // incomplete: unusable
        assertEquals(UserPage(emptyList(), null), parseUserPage(null))
    }

    @Test fun parsesTheDetail() {
        val d = parseUserDetail(
            mapOf(
                "user" to mapOf("uid" to "u1"),
                "counts" to mapOf("experiences" to 4, "hiddenExperiences" to 1.0, "comments" to 9L, "hiddenComments" to -3),
                "history" to listOf(mapOf("action" to "ban_user", "actorId" to "m1", "note" to "spam", "atMillis" to 9L), "junk"),
            ),
        )!!
        assertEquals(UserCounts(4, 1, 9, 0), d.counts)
        assertEquals(listOf(UserHistoryEntry("ban_user", "m1", "spam", 9L)), d.history)
    }

    @Test fun aDetailWithoutAUserIsNull() {
        assertNull(parseUserDetail(mapOf("counts" to emptyMap<String, Any>())))
        assertNull(parseUserDetail(null))
    }

    @Test fun requestCarriesFilterAndCursorButAnEmailLookupHasNoCursor() {
        val c = UserCursor(10L, 2, "u9")
        assertEquals(mapOf("filter" to "all"), usersRequest(UserFilter.ALL, null, null))
        assertEquals(mapOf("filter" to "banned", "cursor" to mapOf("seconds" to 10L, "nanos" to 2, "uid" to "u9")), usersRequest(UserFilter.BANNED, null, c))
        assertEquals(mapOf("filter" to "all", "email" to "a@b.co"), usersRequest(UserFilter.ALL, " a@b.co ", c))
    }

    @Test fun banUpdatesTheRowAndClearsTheMismatchFlag() {
        val rows = listOf(row("a"), row("b").copy(inconsistent = true))
        val out = applyBanToList(rows, "b", banned = true, filter = UserFilter.ALL)
        assertEquals(listOf(false, true), out.map { it.banned })
        assertFalse(out[1].inconsistent)
    }

    @Test fun unbanLeavesTheBannedListButNotTheFullOne() {
        val rows = listOf(row("a", banned = true), row("b", banned = true))
        assertEquals(listOf("b"), applyBanToList(rows, "a", banned = false, filter = UserFilter.BANNED).map { it.uid })
        assertEquals(listOf(false, true), applyBanToList(rows, "a", banned = false, filter = UserFilter.ALL).map { it.banned })
    }
}
