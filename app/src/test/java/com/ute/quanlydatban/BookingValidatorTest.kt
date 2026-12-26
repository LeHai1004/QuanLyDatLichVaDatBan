package com.ute.quanlydatban

import com.ute.quanlydatban.util.BookingValidationError
import com.ute.quanlydatban.util.BookingValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class BookingValidatorTest {

    private val vnTimeZone = TimeZone.getTimeZone(BookingValidator.DEFAULT_TIME_ZONE_ID)
    private val fixedNowMillis: Long = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ROOT).apply {
        timeZone = vnTimeZone
        isLenient = false
    }.parse("26/12/2026 10:00")!!.time

    private fun validateDefault(
        date: String = "26/12/2026",
        time: String = "18:30",
        guestsText: String = "4",
        customerName: String = "Lê Thế Duy",
        customerPhone: String = "0912345678",
        customerEmail: String = "",
        requireEmail: Boolean = false,
        openTime: String = BookingValidator.DEFAULT_OPEN_TIME,
        closeTime: String = BookingValidator.DEFAULT_CLOSE_TIME
    ) = BookingValidator.validate(
        date = date,
        time = time,
        guestsText = guestsText,
        customerName = customerName,
        customerPhone = customerPhone,
        customerEmail = customerEmail,
        requireEmail = requireEmail,
        openTime = openTime,
        closeTime = closeTime,
        nowMillis = fixedNowMillis,
        timeZoneId = BookingValidator.DEFAULT_TIME_ZONE_ID
    )

    @Test
    fun validate_validBooking_returnsSuccess() {
        val result = validateDefault(
            date = "26/12/2026",
            time = "18:30",
            guestsText = "4",
            customerName = "Lê Thế Duy",
            customerPhone = "0912345678",
            customerEmail = "duy.le@ute.edu.vn"
        )

        assertTrue(result.isValid)
        assertNull(result.firstError())
        assertEquals(4, result.parsedGuests)
        assertEquals("0912345678", result.normalizedPhone)
    }

    @Test
    fun validate_isoDateFormat_isAccepted() {
        val result = validateDefault(date = "2026-12-27", time = "12:00")

        assertTrue(result.isValid)
    }

    @Test
    fun validate_pastDateOrTime_returnsPastError() {
        val pastDate = validateDefault(date = "25/12/2026", time = "19:00")
        assertFalse(pastDate.isValid)
        assertEquals(BookingValidationError.PAST_DATE_TIME, pastDate.timeError)

        val pastTimeSameDay = validateDefault(date = "26/12/2026", time = "09:59")
        assertFalse(pastTimeSameDay.isValid)
        assertEquals(BookingValidationError.PAST_DATE_TIME, pastTimeSameDay.timeError)
    }

    @Test
    fun validate_nonExistentDate_returnsDateInvalid() {
        val feb31 = validateDefault(date = "31/02/2026", time = "18:30")
        assertFalse(feb31.isValid)
        assertEquals(BookingValidationError.DATE_INVALID, feb31.dateError)

        val feb29NonLeap = validateDefault(date = "29/02/2026", time = "18:30")
        assertFalse(feb29NonLeap.isValid)
        assertEquals(BookingValidationError.DATE_INVALID, feb29NonLeap.dateError)

        val wrongFormat = validateDefault(date = "26-12-2026", time = "18:30")
        assertFalse(wrongFormat.isValid)
        assertEquals(BookingValidationError.DATE_INVALID, wrongFormat.dateError)
    }

    @Test
    fun validate_blankDateOrTime_returnsEmptyErrors() {
        val result = validateDefault(date = "  ", time = "")

        assertFalse(result.isValid)
        assertEquals(BookingValidationError.DATE_EMPTY, result.dateError)
        assertEquals(BookingValidationError.TIME_EMPTY, result.timeError)
    }

    @Test
    fun validate_invalidTimeFormat_returnsTimeInvalid() {
        assertEquals(BookingValidationError.TIME_INVALID, validateDefault(time = "25:00").timeError)
        assertEquals(BookingValidationError.TIME_INVALID, validateDefault(time = "18:60").timeError)
        assertEquals(BookingValidationError.TIME_INVALID, validateDefault(time = "9:00").timeError)
    }

    @Test
    fun validate_outsideOpenHours_returnsOutsideOpenHoursError() {
        val beforeOpen = validateDefault(date = "27/12/2026", time = "08:30")
        assertFalse(beforeOpen.isValid)
        assertEquals(BookingValidationError.OUTSIDE_OPEN_HOURS, beforeOpen.timeError)

        val afterClose = validateDefault(date = "27/12/2026", time = "22:30")
        assertFalse(afterClose.isValid)
        assertEquals(BookingValidationError.OUTSIDE_OPEN_HOURS, afterClose.timeError)

        // Biên mở/đóng cửa hợp lệ
        assertTrue(validateDefault(date = "27/12/2026", time = "09:00").isValid)
        assertTrue(validateDefault(date = "27/12/2026", time = "22:00").isValid)
    }

    @Test
    fun validate_invalidGuests_returnsExpectedErrors() {
        assertEquals(BookingValidationError.GUESTS_EMPTY, validateDefault(guestsText = "").guestsError)
        assertEquals(BookingValidationError.GUESTS_NOT_NUMBER, validateDefault(guestsText = "bon").guestsError)
        assertEquals(BookingValidationError.GUESTS_OUT_OF_RANGE, validateDefault(guestsText = "0").guestsError)
        assertEquals(BookingValidationError.GUESTS_OUT_OF_RANGE, validateDefault(guestsText = "-2").guestsError)
        assertEquals(BookingValidationError.GUESTS_OUT_OF_RANGE, validateDefault(guestsText = "21").guestsError)

        assertTrue(validateDefault(guestsText = "1").isValid)
        assertTrue(validateDefault(guestsText = "20").isValid)
    }

    @Test
    fun validate_contactName_checksEmptyAndMinLength() {
        assertEquals(BookingValidationError.NAME_EMPTY, validateDefault(customerName = "   ").nameError)
        assertEquals(BookingValidationError.NAME_TOO_SHORT, validateDefault(customerName = " A ").nameError)
        assertTrue(validateDefault(customerName = "An").isValid)
    }

    @Test
    fun validate_vietnamPhone_acceptsValidFormatsAndRejectsInvalid() {
        val withPlus84 = validateDefault(customerPhone = "+84 912 345 678")
        assertTrue(withPlus84.isValid)
        assertEquals("+84912345678", withPlus84.normalizedPhone)

        val withDotsAndDashes = validateDefault(customerPhone = "038.123-4567")
        assertTrue(withDotsAndDashes.isValid)
        assertEquals("0381234567", withDotsAndDashes.normalizedPhone)

        assertEquals(BookingValidationError.PHONE_EMPTY, validateDefault(customerPhone = "").phoneError)
        assertEquals(BookingValidationError.PHONE_INVALID, validateDefault(customerPhone = "0281234567").phoneError)
        assertEquals(BookingValidationError.PHONE_INVALID, validateDefault(customerPhone = "091234567").phoneError)
        assertEquals(BookingValidationError.PHONE_INVALID, validateDefault(customerPhone = "09123456789").phoneError)
    }

    @Test
    fun validate_email_optionalWhenBlankAndValidatedWhenProvided() {
        assertTrue(validateDefault(customerEmail = "").isValid)
        assertTrue(validateDefault(customerEmail = "   ").isValid)
        assertTrue(validateDefault(customerEmail = "sv01.duy@example.com").isValid)

        assertEquals(BookingValidationError.EMAIL_INVALID, validateDefault(customerEmail = "sai-dinh-dang").emailError)
        assertEquals(BookingValidationError.EMAIL_INVALID, validateDefault(customerEmail = "a..b@example.com").emailError)
        assertEquals(
            BookingValidationError.EMAIL_INVALID,
            validateDefault(customerEmail = "", requireEmail = true).emailError
        )
    }

    @Test
    fun validate_multipleInvalidFields_collectsAllErrors() {
        val result = validateDefault(
            date = "31/02/2026",
            time = "25:99",
            guestsText = "0",
            customerName = "A",
            customerPhone = "12345",
            customerEmail = "bad@"
        )

        assertFalse(result.isValid)
        assertEquals(BookingValidationError.DATE_INVALID, result.dateError)
        assertEquals(BookingValidationError.TIME_INVALID, result.timeError)
        assertEquals(BookingValidationError.GUESTS_OUT_OF_RANGE, result.guestsError)
        assertEquals(BookingValidationError.NAME_TOO_SHORT, result.nameError)
        assertEquals(BookingValidationError.PHONE_INVALID, result.phoneError)
        assertEquals(BookingValidationError.EMAIL_INVALID, result.emailError)
    }
}
