package com.ute.quanlydatban

import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.util.isBookingOverdue
import com.ute.quanlydatban.util.isBookingPastTime
import com.ute.quanlydatban.util.parseBookingDateTimeMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class BookingTimeUtilUnitTest {

    private val vnSdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).apply {
        timeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        isLenient = false
    }

    @Test
    fun parseBookingDateTimeMillis_usesVietnamTimezone() {
        val originalDefaultTz = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val parsedMillis = parseBookingDateTimeMillis("09/12/2026", "18:30")
            val expectedMillis = vnSdf.parse("09/12/2026 18:30")?.time

            assertNotNull(parsedMillis)
            assertEquals(expectedMillis, parsedMillis)
        } finally {
            TimeZone.setDefault(originalDefaultTz)
        }
    }

    @Test
    fun isBookingPastTime_returnsExpectedForPastBoundaryAndFuture() {
        val scheduledMillis = vnSdf.parse("09/12/2026 18:30")!!.time

        assertFalse(isBookingPastTime("09/12/2026", "18:30", scheduledMillis - 1L))
        assertFalse(isBookingPastTime("09/12/2026", "18:30", scheduledMillis))
        assertTrue(isBookingPastTime("09/12/2026", "18:30", scheduledMillis + 1L))
    }

    @Test
    fun isBookingPastTime_supportsAllDateFormats() {
        val scheduledMillis = vnSdf.parse("09/12/2026 08:05")!!.time

        assertTrue(isBookingPastTime("2026-12-09", "08:05", scheduledMillis + 60_000L))
        assertTrue(isBookingPastTime("9/12/2026", "8:5", scheduledMillis + 60_000L))
        assertFalse(isBookingPastTime("2026-12-09", "08:05", scheduledMillis - 60_000L))
    }

    @Test
    fun parseAndPastTime_invalidOrBlank_returnsNullAndFalse() {
        assertNull(parseBookingDateTimeMillis("", "18:30"))
        assertNull(parseBookingDateTimeMillis("09/12/2026", ""))
        assertNull(parseBookingDateTimeMillis("32/13/2026", "25:99"))

        assertFalse(isBookingPastTime("", "18:30"))
        assertFalse(isBookingPastTime("09/12/2026", ""))
        assertFalse(isBookingPastTime("invalid", "time"))
    }

    @Test
    fun isBookingOverdue_checksBookingDateAndTime() {
        val scheduledMillis = vnSdf.parse("09/12/2026 18:30")!!.time
        val booking = Booking(id = "B1", date = "09/12/2026", time = "18:30")

        assertFalse(isBookingOverdue(booking, scheduledMillis - 60_000L))
        assertTrue(isBookingOverdue(booking, scheduledMillis + 60_000L))
    }
}
