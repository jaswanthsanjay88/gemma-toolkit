package com.gemmatoolkit.tools.noticecalendar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class NoticeParserTest {

    @Test
    fun parsesCompleteNoticeWithExplicitYear() {
        val raw = """
            ```json
            {
              "event": "Annual Robotics Expo",
              "date": "2027-02-14",
              "time": "10:30 AM",
              "venue": "Main Auditorium",
              "fee": "Free",
              "deadline": "2027-02-10",
              "unclear_fields": []
            }
            ```
        """.trimIndent()
        val parsed = NoticeParser.parseModelJson(raw)
        assertNotNull(parsed)
        assertEquals("Annual Robotics Expo", parsed!!.event)
        assertEquals("2027-02-14", parsed.date)
        assertEquals("10:30 AM", parsed.time)
        assertEquals("Main Auditorium", parsed.venue)
        assertEquals("Free", parsed.fee)
        assertEquals("2027-02-10", parsed.deadline)
        assertTrue(parsed.unclearFields.isEmpty())

        val begin = NoticeParser.parseStrictBeginTime(parsed.date, parsed.time)
        assertNotNull(begin)
        assertFalse(begin!!.isAllDay)
        val cal = Calendar.getInstance().apply { timeInMillis = begin.beginTimeMs }
        assertEquals(2027, cal.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, cal.get(Calendar.MONTH))
        assertEquals(14, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(10, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, cal.get(Calendar.MINUTE))
    }

    @Test
    fun neverGuessesMissingYearOrDate() {
        val raw = """
            {
              "event": "Science Quiz",
              "date": "14 March",
              "time": "2:00 PM",
              "venue": "Room 204",
              "fee": "null",
              "deadline": "",
              "unclear_fields": []
            }
        """.trimIndent()
        val parsed = NoticeParser.parseModelJson(raw)
        assertNotNull(parsed)
        assertEquals("", parsed!!.fee)
        assertTrue("date" in parsed.unclearFields)
        assertTrue("fee" in parsed.unclearFields)
        assertTrue("deadline" in parsed.unclearFields)
        assertNull(NoticeParser.parseStrictBeginTime(parsed.date, parsed.time))
        assertNull(NoticeParser.parseStrictBeginTime("", "10:00 AM"))
    }

    @Test
    fun parsesMonthNameDateWithExplicitYearAsAllDayWhenTimeMissing() {
        val begin = NoticeParser.parseStrictBeginTime("5 Nov 2026", "")
        assertNotNull(begin)
        assertTrue(begin!!.isAllDay)
        val cal = Calendar.getInstance().apply { timeInMillis = begin.beginTimeMs }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, cal.get(Calendar.MONTH))
        assertEquals(5, cal.get(Calendar.DAY_OF_MONTH))
    }
}
