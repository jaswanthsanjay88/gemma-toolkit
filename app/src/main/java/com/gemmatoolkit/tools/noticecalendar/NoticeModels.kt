package com.gemmatoolkit.tools.noticecalendar

import org.json.JSONObject
import java.util.Calendar

data class ExtractedNotice(
    val event: String = "",
    val date: String = "",
    val time: String = "",
    val venue: String = "",
    val fee: String = "",
    val deadline: String = "",
    val unclearFields: Set<String> = emptySet()
)

data class ParsedDateTime(
    val beginTimeMs: Long,
    val isAllDay: Boolean
)

object NoticeParser {
    private val KNOWN_FIELDS = listOf("event", "date", "time", "venue", "fee", "deadline")

    private val PLACEHOLDER_VALUES = setOf(
        "null", "none", "n/a", "na", "unknown", "unclear", "missing", "not specified",
        "not mentioned", "not stated", "tbd", "-"
    )

    private val MONTHS = mapOf(
        "jan" to 0, "january" to 0,
        "feb" to 1, "february" to 1,
        "mar" to 2, "march" to 2,
        "apr" to 3, "april" to 3,
        "may" to 4,
        "jun" to 5, "june" to 5,
        "jul" to 6, "july" to 6,
        "aug" to 7, "august" to 7,
        "sep" to 8, "sept" to 8, "september" to 8,
        "oct" to 9, "october" to 9,
        "nov" to 10, "november" to 10,
        "dec" to 11, "december" to 11
    )

    private val ISO_DATE_REGEX = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val DMY_MONTH_NAME_REGEX = Regex(
        """\b(\d{1,2})(?:st|nd|rd|th)?\s+([A-Za-z]{3,9}),?\s+(\d{4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val MDY_MONTH_NAME_REGEX = Regex(
        """\b([A-Za-z]{3,9})\s+(\d{1,2})(?:st|nd|rd|th)?,?\s+(\d{4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val TIME_REGEX = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""", RegexOption.IGNORE_CASE)

    fun parseModelJson(raw: String): ExtractedNotice? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val json = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return null

        fun clean(key: String): String {
            val v = json.optString(key, "").trim()
            return if (v.lowercase() in PLACEHOLDER_VALUES) "" else v
        }

        val unclear = mutableSetOf<String>()
        val unclearArr = json.optJSONArray("unclear_fields")
        if (unclearArr != null) {
            for (i in 0 until unclearArr.length()) {
                val item = unclearArr.optString(i, "").trim().lowercase()
                if (item in KNOWN_FIELDS) unclear.add(item)
            }
        }

        val notice = ExtractedNotice(
            event = clean("event"),
            date = clean("date"),
            time = clean("time"),
            venue = clean("venue"),
            fee = clean("fee"),
            deadline = clean("deadline"),
            unclearFields = unclear
        )

        val computedUnclear = computeUnclearFields(notice)
        return notice.copy(unclearFields = computedUnclear)
    }

    /**
     * Marks any missing field, plus flags `date` as unclear if it does not include
     * an explicit 4-digit year — we NEVER guess a missing date or year.
     */
    fun computeUnclearFields(notice: ExtractedNotice): Set<String> {
        val out = notice.unclearFields.toMutableSet()
        if (notice.event.isBlank()) out.add("event")
        if (notice.date.isBlank() || !hasExplicitYear(notice.date)) out.add("date")
        if (notice.time.isBlank()) out.add("time")
        if (notice.venue.isBlank()) out.add("venue")
        if (notice.fee.isBlank()) out.add("fee")
        if (notice.deadline.isBlank()) out.add("deadline")
        return out
    }

    fun hasExplicitYear(dateText: String): Boolean =
        Regex("""\b(19|20)\d{2}\b""").containsMatchIn(dateText)

    /**
     * Parses an unambiguous date with an explicit 4-digit year into epoch milliseconds
     * for CalendarContract.EXTRA_EVENT_BEGIN_TIME. Returns null if date or year is missing
     * or ambiguous — NEVER guesses today's date or the current year.
     */
    fun parseStrictBeginTime(dateText: String, timeText: String): ParsedDateTime? {
        val trimmedDate = dateText.trim()
        if (trimmedDate.isEmpty() || !hasExplicitYear(trimmedDate)) return null

        var year: Int? = null
        var monthZeroBased: Int? = null
        var day: Int? = null

        ISO_DATE_REGEX.find(trimmedDate)?.let { m ->
            year = m.groupValues[1].toIntOrNull()
            monthZeroBased = m.groupValues[2].toIntOrNull()?.minus(1)
            day = m.groupValues[3].toIntOrNull()
        }

        if (year == null) {
            DMY_MONTH_NAME_REGEX.find(trimmedDate)?.let { m ->
                val mon = MONTHS[m.groupValues[2].lowercase()]
                if (mon != null) {
                    day = m.groupValues[1].toIntOrNull()
                    monthZeroBased = mon
                    year = m.groupValues[3].toIntOrNull()
                }
            }
        }

        if (year == null) {
            MDY_MONTH_NAME_REGEX.find(trimmedDate)?.let { m ->
                val mon = MONTHS[m.groupValues[1].lowercase()]
                if (mon != null) {
                    monthZeroBased = mon
                    day = m.groupValues[2].toIntOrNull()
                    year = m.groupValues[3].toIntOrNull()
                }
            }
        }

        val y = year ?: return null
        val mo = monthZeroBased ?: return null
        val d = day ?: return null
        if (mo !in 0..11 || d !in 1..31) return null

        val cal = Calendar.getInstance().apply {
            isLenient = false
            clear()
        }

        val parsedTime = parseStrictTime(timeText)
        return try {
            if (parsedTime != null) {
                cal.set(y, mo, d, parsedTime.first, parsedTime.second, 0)
                ParsedDateTime(beginTimeMs = cal.timeInMillis, isAllDay = false)
            } else {
                cal.set(y, mo, d, 0, 0, 0)
                ParsedDateTime(beginTimeMs = cal.timeInMillis, isAllDay = true)
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseStrictTime(timeText: String): Pair<Int, Int>? {
        val trimmed = timeText.trim()
        if (trimmed.isEmpty()) return null
        val match = TIME_REGEX.find(trimmed) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: 0
        val amPm = match.groupValues[3].lowercase()
        if (minute !in 0..59) return null

        if (amPm == "pm" && hour in 1..11) hour += 12
        else if (amPm == "am" && hour == 12) hour = 0
        else if (amPm.isEmpty() && !trimmed.contains(":")) return null

        if (hour !in 0..23) return null
        return hour to minute
    }

    fun buildCalendarDescription(notice: ExtractedNotice): String {
        val lines = mutableListOf<String>()
        if (notice.fee.isNotBlank()) lines.add("Fee: ${notice.fee}")
        if (notice.deadline.isNotBlank()) lines.add("Deadline: ${notice.deadline}")
        if (notice.date.isNotBlank() && parseStrictBeginTime(notice.date, notice.time) == null) {
            lines.add("Date noted on poster (verify): ${notice.date}")
        }
        if (notice.time.isNotBlank() && parseStrictTime(notice.time) == null) {
            lines.add("Time noted on poster (verify): ${notice.time}")
        }
        val missing = buildList {
            if (notice.date.isBlank() || !hasExplicitYear(notice.date)) add("date/year")
            if (notice.time.isBlank()) add("time")
            if (notice.venue.isBlank()) add("venue")
            if (notice.fee.isBlank()) add("fee")
            if (notice.deadline.isBlank()) add("deadline")
        }
        if (missing.isNotEmpty()) {
            lines.add("Missing or unclear from notice: ${missing.joinToString(", ")}")
        }
        return lines.joinToString("\n")
    }
}
