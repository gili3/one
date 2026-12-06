package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationLogicTest {
    private val all = NotificationPrefs()
    private fun exp(type: String = "experience_approved", uid: String? = "u1", placeId: String? = "p1") =
        listOfNotNull("type" to type, uid?.let { "uid" to it }, placeId?.let { "placeId" to it }, "placeName" to " مقهى النيل ").toMap()

    @Test fun approvedExperienceOpensItsPlace() {
        val n = parseNotice(exp(), "u1", all)!!
        assertEquals(NoticeType.EXPERIENCE_APPROVED, n.type)
        assertEquals(ShareTarget(ShareKind.PLACE, "p1"), n.target)
        assertEquals("مقهى النيل", n.placeName)
        assertEquals("jarrabt://place/p1", n.link())
        assertEquals(NoticeType.EXPERIENCE_REJECTED, parseNotice(exp("experience_rejected"), "u1", all)!!.type)
    }

    @Test fun commentNoticeOpensThePlaceAndNamesTheCommenter() {
        val n = parseNotice(exp("comment_new") + ("userName" to "أحمد"), "u1", all)!!
        assertEquals(NoticeType.COMMENT_NEW, n.type)
        assertEquals("أحمد", n.userName)
        assertEquals(NoticeCategory.COMMENTS, n.type.category)
    }

    @Test fun eventNoticeNeedsNoRecipientAndOpensTheEvent() {
        val n = parseNotice(mapOf("type" to "event_new", "eventId" to "e1", "title" to "مهرجان"), "u1", all)!!
        assertEquals(ShareTarget(ShareKind.EVENT, "e1"), n.target)
        assertEquals("jarrabt://event/e1", n.link())
        assertEquals("مهرجان", n.eventTitle)
    }

    @Test fun anotherAccountOrNobodySignedInSeesNothing() {
        assertNull(parseNotice(exp(uid = "u2"), "u1", all))
        assertNull(parseNotice(exp(), null, all))
        assertNull(parseNotice(exp(), "", all))
        // a direct notice without its recipient is never shown
        assertNull(parseNotice(exp(uid = null), "u1", all))
        assertNull(parseNotice(exp("comment_new", uid = null), "u1", all))
        // a topic notice that claims a different recipient is refused too
        assertNull(parseNotice(mapOf("type" to "event_new", "eventId" to "e1", "uid" to "u2"), "u1", all))
    }

    @Test fun eventReminderIsDirectOpensTheEventAndFollowsTheEventsSwitch() {
        val data = mapOf("type" to "event_reminder", "uid" to "u1", "eventId" to "e1", "title" to "مهرجان")
        val n = parseNotice(data, "u1", all)!!
        assertEquals(NoticeType.EVENT_REMINDER, n.type)
        assertEquals(NoticeCategory.EVENTS, n.type.category)
        assertEquals("jarrabt://event/e1", n.link())
        assertEquals("مهرجان", n.eventTitle)
        assertNull(parseNotice(data, "u2", all)) // another account on the same device
        assertNull(parseNotice(data - "uid", "u1", all)) // a reminder always names its recipient
        assertNull(parseNotice(data, "u1", NotificationPrefs(events = false)))
        assertNull(parseNotice(data - "eventId", "u1", all))
    }

    @Test fun aSwitchedOffCategoryShowsNothingButOthersStillDo() {
        val off = NotificationPrefs(comments = false)
        assertNull(parseNotice(exp("comment_new"), "u1", off))
        assertTrue(parseNotice(exp("experience_approved"), "u1", off) != null)
        assertNull(parseNotice(mapOf("type" to "event_new", "eventId" to "e1"), "u1", NotificationPrefs(events = false)))
    }

    @Test fun malformedOrUnknownDataShowsNothing() {
        assertNull(parseNotice(emptyMap(), "u1", all))
        assertNull(parseNotice(exp("something_else"), "u1", all))
        assertNull(parseNotice(exp(placeId = null), "u1", all))
        assertNull(parseNotice(exp(placeId = "a/b"), "u1", all))
        assertNull(parseNotice(exp(placeId = "x".repeat(129)), "u1", all))
        assertNull(parseNotice(mapOf("type" to "event_new"), "u1", all))
        assertNull(parseNotice(mapOf("type" to "event_new", "eventId" to "e 1"), "u1", all))
    }

    @Test fun missingSwitchesMeanOnAndOnlyFalseTurnsOff() {
        assertEquals(all, NotificationPrefs.fromFields(null))
        assertEquals(all, NotificationPrefs.fromFields(emptyMap()))
        val p = NotificationPrefs.fromFields(mapOf("comments" to false, "events" to "weird"))
        assertFalse(p.comments)
        assertTrue(p.events)
        assertTrue(p.experiences)
    }

    @Test fun switchesRoundTripThroughTheDocumentFields() {
        val p = NotificationPrefs(experiences = false, comments = true, events = false)
        assertEquals(setOf("experiences", "comments", "events"), p.toFields().keys) // exactly what the rules allow besides updatedAt
        assertEquals(p, NotificationPrefs.fromFields(p.toFields()))
        assertFalse(all.withCategory(NoticeCategory.EVENTS, false).events)
        assertTrue(all.withCategory(NoticeCategory.EVENTS, false).comments)
    }

    @Test fun deviceIdIsTheSha256HexTheRulesRequire() {
        // SHA-256("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", deviceDocId("abc"))
        val id = deviceDocId("some-fcm-token-value-0123456789")
        assertTrue(Regex("^[0-9a-f]{64}$").matches(id))
        assertEquals(id, deviceDocId("some-fcm-token-value-0123456789"))
    }

    @Test fun onlyTokensWithinTheRulesLimitsAreRegistered() {
        assertFalse(isRegistrableToken("short"))
        assertTrue(isRegistrableToken("x".repeat(20)))
        assertTrue(isRegistrableToken("x".repeat(4096)))
        assertFalse(isRegistrableToken("x".repeat(4097)))
    }

    @Test fun topicsMatchTheServerNamesAndRejectBadCityIds() {
        assertEquals("events_khartoum", eventsTopic("khartoum"))
        assertNull(eventsTopic("a b"))
        assertNull(eventsTopic(""))
        assertNull(eventsTopic("x".repeat(101)))
    }

    @Test fun topicChangesJoinEveryCityWhileOnAndLeaveAllWhenOff() {
        val on = topicChanges(listOf("khartoum", "omdurman", "bad id"), eventsOn = true, joined = emptySet())
        assertEquals(setOf("events_khartoum", "events_omdurman"), on.subscribe)
        assertTrue(on.unsubscribe.isEmpty())
        val again = topicChanges(listOf("khartoum", "omdurman"), eventsOn = true, joined = on.subscribe)
        assertTrue(again.subscribe.isEmpty() && again.unsubscribe.isEmpty())
        val removedCity = topicChanges(listOf("khartoum"), eventsOn = true, joined = on.subscribe)
        assertEquals(setOf("events_omdurman"), removedCity.unsubscribe)
        val off = topicChanges(listOf("khartoum", "omdurman"), eventsOn = false, joined = on.subscribe)
        assertEquals(on.subscribe, off.unsubscribe)
        assertTrue(off.subscribe.isEmpty())
    }
}
