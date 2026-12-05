package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class WeeklyScheduleTest {
    private val utc = TimeZone.getTimeZone("UTC")

    /** UTC wall-clock on the given December 2026 day (Thu 3, Fri 4, Sat 5, Sun 6). */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.DECEMBER, day, hour, minute, 0) }.timeInMillis

    private val design = WeeklySchedule.default() // Sat–Thu 9 ص–11 م, Friday closed

    private fun place(schedule: WeeklySchedule?, text: String = "") = Place(
        id = "p", name = "مقهى", categoryId = "c", cityId = "k", description = "", address = "", lat = 15.5, lng = 32.5,
        geohash = "", photos = emptyList(), phone = "", workingHours = text, status = "active", featured = false,
        ratingAvg = 0.0, ratingCount = 0, schedule = schedule,
    )

    @Test fun defaultMatchesTheDesign() {
        assertTrue(design.isValid)
        assertTrue(design.day(Calendar.SATURDAY).open)
        assertFalse(design.day(Calendar.FRIDAY).open)
        assertEquals(540, design.day(Calendar.THURSDAY).openMin)
        assertEquals(1380, design.day(Calendar.THURSDAY).closeMin)
    }

    @Test fun textGroupsConsecutiveDaysAndNamesClosedDays() {
        assertEquals("السبت–الخميس 9 ص–11 م، الجمعة مغلق", design.toText())
    }

    @Test fun everyDaySameHoursReadsDaily() {
        val all = WeeklySchedule((1..7).associateWith { DayHours(true, 18 * 60, 26 * 60) })
        assertEquals("يومياً 6 م–2 ص", all.toText())
    }

    @Test fun aroundTheClockText() {
        val all = WeeklySchedule((1..7).associateWith { DayHours(true, 0, 1440) })
        assertEquals("يومياً 24 ساعة", all.toText())
        assertEquals(OpenStatus.Open(null), all.toOpeningHours().statusAt(at(3, 3), utc))
    }

    @Test fun differentHoursPerDay() {
        val s = design.withDay(Calendar.FRIDAY, DayHours(true, 14 * 60, 22 * 60))
        assertEquals("السبت–الخميس 9 ص–11 م، الجمعة 2 م–10 م", s.toText())
    }

    @Test fun nothingOpenHasNoTextAndIsInvalid() {
        val none = WeeklySchedule((1..7).associateWith { DayHours.CLOSED })
        assertEquals("", none.toText())
        assertFalse(none.isValid)
    }

    @Test fun statusFollowsTheSchedule() {
        val h = design.toOpeningHours()
        assertEquals(OpenStatus.Open(23 * 60), h.statusAt(at(3, 12), utc))    // Thursday noon
        assertEquals(OpenStatus.Closed, h.statusAt(at(3, 8), utc))             // before opening
        assertEquals(OpenStatus.Closed, h.statusAt(at(4, 12), utc))            // Friday closed
        assertEquals(OpenStatus.Open(23 * 60), h.statusAt(at(5, 12), utc))     // Saturday
    }

    @Test fun pastMidnightKeepsYesterdaysShiftOpen() {
        val late = WeeklySchedule((1..7).associateWith { DayHours(true, 18 * 60, 26 * 60) }).toOpeningHours()
        assertEquals(OpenStatus.Open(2 * 60), late.statusAt(at(3, 1), utc))
        assertEquals(OpenStatus.Closed, late.statusAt(at(3, 12), utc))
    }

    @Test fun derivedTextAgreesWithTheStructuredStatusAllWeek() {
        val schedules = listOf(
            design,
            design.withDay(Calendar.FRIDAY, DayHours(true, 14 * 60, 22 * 60)),
            WeeklySchedule((1..7).associateWith { DayHours(true, 18 * 60, 26 * 60) }),
            WeeklySchedule((1..7).associateWith { DayHours(true, 9 * 60 + 30, 23 * 60 + 30) }),
            WeeklySchedule((1..7).associateWith { DayHours(true, 0, 1440) }),
        )
        for (s in schedules) {
            val structured = s.toOpeningHours()
            val parsed = parseOpeningHours(s.toText())
            assertNotNull("text must be readable: ${s.toText()}", parsed)
            // Every half hour of the week 3–9 Dec 2026.
            for (day in 3..9) for (m in 0 until 1440 step 30) {
                val t = at(day, m / 60, m % 60)
                assertEquals("${s.toText()} @ day $day ${m / 60}:${m % 60}", structured.statusAt(t, utc), parsed!!.statusAt(t, utc))
            }
        }
    }

    @Test fun firestoreShapeRoundTrips() {
        val stored = design.toFirestore()
        assertEquals(setOf("1", "2", "3", "4", "5", "6", "7"), stored.keys)
        assertEquals(mapOf<String, Any>("on" to true, "from" to 540, "to" to 1380), stored.getValue("7"))
        assertEquals(design, parseSchedule(stored))
        // Firestore returns numbers as Long.
        val asLongs = stored.mapValues { (_, v) -> v.mapValues { (_, x) -> if (x is Int) x.toLong() else x } }
        assertEquals(design, parseSchedule(asLongs))
    }

    @Test fun malformedStoredScheduleIsIgnoredNotGuessed() {
        assertNull(parseSchedule(null))
        assertNull(parseSchedule("always open"))
        assertNull(parseSchedule(design.toFirestore() - "3"))                                            // a day missing
        assertNull(parseSchedule(design.toFirestore() + ("3" to mapOf<String, Any>("on" to true, "from" to 600))))    // no closing time
        assertNull(parseSchedule(design.toFirestore() + ("3" to mapOf<String, Any>("on" to true, "from" to 600, "to" to 600)))) // zero length
        assertNull(parseSchedule((1..7).associate { it.toString() to mapOf<String, Any>("on" to false, "from" to 540, "to" to 1380) })) // nothing open
    }

    @Test fun readersPreferTheScheduleAndFallBackToText() {
        val structured = place(design, text = "حسب الطلب")
        assertEquals(design.toOpeningHours().statusAt(at(3, 12), utc), structured.openingHours()!!.statusAt(at(3, 12), utc))
        assertEquals("السبت–الخميس 9 ص–11 م، الجمعة مغلق", structured.hoursText())

        val legacy = place(null, text = "السبت–الخميس 9ص–10م")
        assertEquals(OpenStatus.Open(22 * 60), legacy.openingHours()!!.statusAt(at(3, 12), utc))
        assertEquals("السبت–الخميس 9ص–10م", legacy.hoursText())

        assertNull(place(null, text = "").openingHours())
        assertEquals("", place(null, text = "  ").hoursText())
    }

    @Test fun pickerRulesKeepEveryDayValid() {
        val d = DayHours(true, 9 * 60, 23 * 60)
        // A closing time at or before the opening time means the next day.
        assertEquals(DayHours(true, 9 * 60, 2 * 60 + 1440), d.withCloseOfDay(2 * 60))
        // Moving the opening time onto the closing time nudges the closing time by one step.
        val moved = d.withOpen(23 * 60)
        assertTrue(moved.isValid)
        assertEquals(23 * 60 + SCHEDULE_STEP, moved.closeMin)
        // Midnight open + midnight close is the "24 hours" day.
        val full = DayHours(true, 0, 1440)
        assertTrue(full.aroundTheClock)
        assertTrue(full.isValid)
        assertEquals(1440, DayHours(true, 540, 600).withOpen(0).withCloseOfDay(0).closeMin)
        // Closing choices never include the opening time (except from midnight).
        assertFalse(9 * 60 in closeChoicesFor(d))
        assertTrue(0 in closeChoicesFor(full))
        // Every combination the picker can build is valid.
        for (open in OPEN_TIME_CHOICES) for (close in closeChoicesFor(DayHours(true, open, open + 30))) {
            assertTrue("open=$open close=$close", DayHours(true, open, open + 30).withCloseOfDay(close).isValid)
        }
    }

    @Test fun copyToOpenDaysLeavesClosedDaysAlone() {
        val edited = design.withDay(Calendar.SATURDAY, DayHours(true, 10 * 60, 20 * 60))
        val copied = edited.copyHoursToOpenDays(Calendar.SATURDAY)
        assertEquals(DayHours(true, 600, 1200), copied.day(Calendar.WEDNESDAY))
        assertFalse(copied.day(Calendar.FRIDAY).open)
    }

    @Test fun encodeDecodeKeepsEditorStateAcrossRotation() {
        assertEquals(design, decodeSchedule(design.encode()))
        assertNull(decodeSchedule(""))
        assertNull(decodeSchedule("1,540,1380"))
        assertNull(decodeSchedule("x,1,2;1,1,2;1,1,2;1,1,2;1,1,2;1,1,2;1,1,2"))
    }

    // ---- Two shifts in a day ----

    private val split = DayHours(true, 9 * 60, 13 * 60, 16 * 60, 23 * 60) // 9 ص–1 م و4 م–11 م

    @Test fun twoShiftsTextAndStatus() {
        val s = design.withDay(Calendar.SATURDAY, split)
        assertEquals("السبت 9 ص–1 م و4 م–11 م، الأحد–الخميس 9 ص–11 م، الجمعة مغلق", s.toText())
        val h = s.toOpeningHours()
        assertEquals(OpenStatus.Open(13 * 60), h.statusAt(at(5, 10), utc))   // Saturday morning shift
        assertEquals(OpenStatus.Closed, h.statusAt(at(5, 14), utc))          // the break
        assertEquals(OpenStatus.Open(23 * 60), h.statusAt(at(5, 17), utc))   // evening shift
    }

    @Test fun twoShiftsTextIsReadBackByTheParser() {
        val schedules = listOf(
            design.withDay(Calendar.SATURDAY, split),
            WeeklySchedule((1..7).associateWith { DayHours(true, 8 * 60, 12 * 60, 18 * 60, 26 * 60) }), // evening shift past midnight
        )
        for (s in schedules) {
            val parsed = parseOpeningHours(s.toText())
            assertNotNull("text must be readable: ${s.toText()}", parsed)
            for (day in 3..9) for (m in 0 until 1440 step 30) {
                val t = at(day, m / 60, m % 60)
                assertEquals("${s.toText()} @ day $day ${m / 60}:${m % 60}", s.toOpeningHours().statusAt(t, utc), parsed!!.statusAt(t, utc))
            }
        }
    }

    @Test fun secondShiftValidity() {
        assertTrue(split.isValid)
        assertFalse(split.copy(secondOpenMin = null).isValid)                    // half of a shift
        assertFalse(split.copy(secondOpenMin = 12 * 60).isValid)                 // starts before the first shift ends
        assertFalse(split.copy(secondOpenMin = 13 * 60).isValid)                 // starts when the first ends (no break)
        assertFalse(split.copy(secondCloseMin = 16 * 60).isValid)                // zero length
        assertFalse(DayHours(true, 18 * 60, 26 * 60, 27 * 60, 28 * 60).isValid)  // first shift runs past midnight
        assertFalse(split.copy(secondCloseMin = 24 * 60 + 10 * 60).isValid)      // runs into tomorrow's first shift
        assertTrue(split.copy(secondCloseMin = 24 * 60 + 9 * 60).isValid)        // ends exactly when tomorrow opens
        assertTrue(DayHours(false, 540, 1380, 5, 6).isValid)                      // closed days are always valid
    }

    @Test fun firestoreStoresTheSecondShiftOnlyWhenPresent() {
        val s = design.withDay(Calendar.SATURDAY, split)
        val stored = s.toFirestore()
        assertEquals(mapOf<String, Any>("on" to true, "from" to 540, "to" to 780, "from2" to 960, "to2" to 1380), stored.getValue("7"))
        assertEquals(setOf("on", "from", "to"), stored.getValue("1").keys)
        assertEquals(s, parseSchedule(stored))
        val asLongs = stored.mapValues { (_, v) -> v.mapValues { (_, x) -> if (x is Int) x.toLong() else x } }
        assertEquals(s, parseSchedule(asLongs))
        // Half a second shift, or a bad one, is malformed (ignored, never guessed).
        assertNull(parseSchedule(stored + ("7" to mapOf<String, Any>("on" to true, "from" to 540, "to" to 780, "from2" to 960))))
        assertNull(parseSchedule(stored + ("7" to mapOf<String, Any>("on" to true, "from" to 540, "to" to 780, "from2" to "x", "to2" to 1380))))
        assertNull(parseSchedule(stored + ("7" to mapOf<String, Any>("on" to true, "from" to 540, "to" to 780, "from2" to 700, "to2" to 1380)))) // overlaps
    }

    @Test fun encodeDecodeKeepsTheSecondShift() {
        val s = design.withDay(Calendar.SATURDAY, split)
        assertEquals(s, decodeSchedule(s.encode()))
        assertTrue(design.encode().split(";").all { it.split(",").size == 3 }) // no second shift: the unchanged 3-field form
        assertNull(decodeSchedule("1,540,1380,1;1,1,2;1,1,2;1,1,2;1,1,2;1,1,2;1,1,2")) // 4 fields
    }

    @Test fun pickerBuildsOnlyValidSecondShifts() {
        val first = DayHours(true, 9 * 60, 13 * 60)
        val added = first.withSecondShift()
        assertTrue(added.hasSecond)
        assertTrue(added.isValid)
        assertEquals(15 * 60, added.secondOpenMin)
        assertEquals(18 * 60, added.secondCloseMin)
        // No room after a shift that ends at midnight or later.
        assertFalse(DayHours(true, 18 * 60, 24 * 60).withSecondShift().hasSecond)
        assertFalse(DayHours(true, 18 * 60, 26 * 60).withSecondShift().hasSecond)
        assertFalse(DayHours(true, 9 * 60, 23 * 60 + 30).withSecondShift().hasSecond)
        // Every combination the picker offers is valid.
        for (o2 in added.secondOpenChoices()) {
            val d = added.withSecondOpen(o2)
            assertTrue("open2=$o2", d.isValid)
            for (c2 in d.secondCloseChoices()) assertTrue("open2=$o2 close2=$c2", d.withSecondCloseOfDay(c2).isValid)
        }
        assertFalse(added.withoutSecond().hasSecond)
    }

    @Test fun movingTheFirstShiftDropsASecondShiftThatNoLongerFits() {
        val d = DayHours(true, 9 * 60, 13 * 60, 14 * 60, 20 * 60)
        val later = d.withCloseOfDay(15 * 60) // first now ends after the second starts
        assertTrue(later.isValid)
        assertFalse(later.hasSecond)
        assertTrue(d.withOpen(8 * 60).hasSecond) // still fits: kept
    }

    @Test fun copyToOpenDaysCopiesTheSecondShiftToo() {
        val copied = design.withDay(Calendar.SATURDAY, split).copyHoursToOpenDays(Calendar.SATURDAY)
        assertEquals(split, copied.day(Calendar.WEDNESDAY))
        assertFalse(copied.day(Calendar.FRIDAY).open)
    }
}
