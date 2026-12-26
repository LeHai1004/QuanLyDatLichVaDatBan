package com.ute.quanlydatban.util

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

enum class BookingValidationError {
    DATE_EMPTY,
    DATE_INVALID,
    TIME_EMPTY,
    TIME_INVALID,
    PAST_DATE_TIME,
    OUTSIDE_OPEN_HOURS,
    GUESTS_EMPTY,
    GUESTS_NOT_NUMBER,
    GUESTS_OUT_OF_RANGE,
    NAME_EMPTY,
    NAME_TOO_SHORT,
    PHONE_EMPTY,
    PHONE_INVALID,
    EMAIL_INVALID
}

data class BookingValidationResult(
    val dateError: BookingValidationError? = null,
    val timeError: BookingValidationError? = null,
    val guestsError: BookingValidationError? = null,
    val nameError: BookingValidationError? = null,
    val phoneError: BookingValidationError? = null,
    val emailError: BookingValidationError? = null,
    val parsedGuests: Int? = null,
    val normalizedPhone: String? = null
) {
    val isValid: Boolean
        get() = dateError == null &&
            timeError == null &&
            guestsError == null &&
            nameError == null &&
            phoneError == null &&
            emailError == null

    fun firstError(): BookingValidationError? =
        dateError ?: timeError ?: guestsError ?: nameError ?: phoneError ?: emailError
}

/**
 * Kiểm tra hợp lệ dữ liệu đặt bàn thuần Kotlin để tái sử dụng ở UI và chạy Unit Test JVM.
 */
object BookingValidator {

    const val DATE_FORMAT_DISPLAY = "dd/MM/yyyy"
    const val DATE_FORMAT_ISO = "yyyy-MM-dd"
    const val TIME_FORMAT = "HH:mm"
    const val DEFAULT_TIME_ZONE_ID = "Asia/Ho_Chi_Minh"
    const val DEFAULT_OPEN_TIME = "09:00"
    const val DEFAULT_CLOSE_TIME = "22:00"
    const val MIN_GUESTS = 1
    const val MAX_GUESTS = 20
    const val MIN_NAME_LENGTH = 2

    private val DATE_DISPLAY_REGEX = Regex("^\\d{2}/\\d{2}/\\d{4}$")
    private val DATE_ISO_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME_REGEX = Regex("^\\d{2}:\\d{2}$")
    private val PHONE_SEPARATORS_REGEX = Regex("[\\s.-]")
    // Chấp nhận đầu số di động VN (0 hoặc +84 theo sau bởi 3/5/7/8/9 và đủ 8 chữ số cuối).
    private val VN_PHONE_REGEX = Regex("^(0|\\+84)[35789]\\d{8}$")
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validate(
        date: String,
        time: String,
        guestsText: String,
        customerName: String,
        customerPhone: String,
        customerEmail: String = "",
        requireEmail: Boolean = false,
        openTime: String = DEFAULT_OPEN_TIME,
        closeTime: String = DEFAULT_CLOSE_TIME,
        nowMillis: Long = System.currentTimeMillis(),
        timeZoneId: String = DEFAULT_TIME_ZONE_ID,
        minGuests: Int = MIN_GUESTS,
        maxGuests: Int = MAX_GUESTS
    ): BookingValidationResult {
        val tz = TimeZone.getTimeZone(timeZoneId)
        val cleanDate = date.trim()
        val cleanTime = time.trim()

        var dateError: BookingValidationError? = null
        var timeError: BookingValidationError? = null

        val datePattern = resolveDatePattern(cleanDate)
        val parsedDateValid = when {
            cleanDate.isEmpty() -> {
                dateError = BookingValidationError.DATE_EMPTY
                false
            }
            datePattern == null || parseStrictMillis(cleanDate, datePattern, tz) == null -> {
                dateError = BookingValidationError.DATE_INVALID
                false
            }
            else -> true
        }

        val timeMinutes = when {
            cleanTime.isEmpty() -> {
                timeError = BookingValidationError.TIME_EMPTY
                null
            }
            !TIME_REGEX.matches(cleanTime) -> {
                timeError = BookingValidationError.TIME_INVALID
                null
            }
            else -> parseTimeToMinutesStrict(cleanTime).also {
                if (it == null) timeError = BookingValidationError.TIME_INVALID
            }
        }

        if (parsedDateValid && timeMinutes != null && datePattern != null) {
            val scheduledMillis = parseStrictMillis(
                value = "$cleanDate $cleanTime",
                pattern = "$datePattern $TIME_FORMAT",
                tz = tz
            )
            if (scheduledMillis == null) {
                dateError = BookingValidationError.DATE_INVALID
            } else if (scheduledMillis < nowMillis) {
                timeError = BookingValidationError.PAST_DATE_TIME
            } else {
                val effectiveOpen = openTime.trim().ifEmpty { DEFAULT_OPEN_TIME }
                val effectiveClose = closeTime.trim().ifEmpty { DEFAULT_CLOSE_TIME }
                val openMinutes = parseTimeToMinutesStrict(effectiveOpen)
                val closeMinutes = parseTimeToMinutesStrict(effectiveClose)
                if (openMinutes != null && closeMinutes != null &&
                    !isWithinOpenHours(timeMinutes, openMinutes, closeMinutes)
                ) {
                    timeError = BookingValidationError.OUTSIDE_OPEN_HOURS
                }
            }
        }

        val (guestsError, parsedGuests) = validateGuests(guestsText, minGuests, maxGuests)
        val nameError = validateName(customerName)
        val (phoneError, normalizedPhone) = validatePhone(customerPhone)
        val emailError = validateEmail(customerEmail, requireEmail)

        return BookingValidationResult(
            dateError = dateError,
            timeError = timeError,
            guestsError = guestsError,
            nameError = nameError,
            phoneError = phoneError,
            emailError = emailError,
            parsedGuests = parsedGuests,
            normalizedPhone = normalizedPhone
        )
    }

    fun normalizePhone(rawPhone: String): String =
        rawPhone.trim().replace(PHONE_SEPARATORS_REGEX, "")

    private fun resolveDatePattern(dateStr: String): String? = when {
        DATE_DISPLAY_REGEX.matches(dateStr) -> DATE_FORMAT_DISPLAY
        DATE_ISO_REGEX.matches(dateStr) -> DATE_FORMAT_ISO
        else -> null
    }

    private fun parseStrictMillis(value: String, pattern: String, tz: TimeZone): Long? {
        val sdf = SimpleDateFormat(pattern, Locale.ROOT).apply {
            timeZone = tz
            isLenient = false
        }
        val pos = ParsePosition(0)
        val parsed = sdf.parse(value, pos) ?: return null
        // Đảm bảo toàn bộ chuỗi khớp mẫu, không chấp nhận ký tự thừa phía sau.
        return if (pos.index == value.length) parsed.time else null
    }

    private fun parseTimeToMinutesStrict(timeStr: String): Int? {
        if (!TIME_REGEX.matches(timeStr)) return null
        val hour = timeStr.substring(0, 2).toIntOrNull() ?: return null
        val minute = timeStr.substring(3, 5).toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    private fun isWithinOpenHours(selected: Int, open: Int, close: Int): Boolean {
        return if (close < open) {
            // Hỗ trợ quán mở qua nửa đêm (ví dụ 18:00 - 02:00).
            selected >= open || selected <= close
        } else {
            selected in open..close
        }
    }

    private fun validateGuests(
        guestsText: String,
        minGuests: Int,
        maxGuests: Int
    ): Pair<BookingValidationError?, Int?> {
        val clean = guestsText.trim()
        if (clean.isEmpty()) return BookingValidationError.GUESTS_EMPTY to null
        val count = clean.toIntOrNull() ?: return BookingValidationError.GUESTS_NOT_NUMBER to null
        if (count !in minGuests..maxGuests) return BookingValidationError.GUESTS_OUT_OF_RANGE to null
        return null to count
    }

    private fun validateName(customerName: String): BookingValidationError? {
        val clean = customerName.trim()
        return when {
            clean.isEmpty() -> BookingValidationError.NAME_EMPTY
            clean.length < MIN_NAME_LENGTH -> BookingValidationError.NAME_TOO_SHORT
            else -> null
        }
    }

    private fun validatePhone(customerPhone: String): Pair<BookingValidationError?, String?> {
        val clean = customerPhone.trim()
        if (clean.isEmpty()) return BookingValidationError.PHONE_EMPTY to null
        val normalized = normalizePhone(clean)
        return if (VN_PHONE_REGEX.matches(normalized)) {
            null to normalized
        } else {
            BookingValidationError.PHONE_INVALID to null
        }
    }

    private fun validateEmail(customerEmail: String, requireEmail: Boolean): BookingValidationError? {
        val clean = customerEmail.trim()
        if (clean.isEmpty()) {
            return if (requireEmail) BookingValidationError.EMAIL_INVALID else null
        }
        if (!EMAIL_REGEX.matches(clean)) return BookingValidationError.EMAIL_INVALID
        val localPart = clean.substringBefore('@')
        val domainPart = clean.substringAfter('@')
        if (localPart.startsWith('.') || localPart.endsWith('.') || localPart.contains("..")) {
            return BookingValidationError.EMAIL_INVALID
        }
        if (domainPart.startsWith('.') || domainPart.endsWith('.') || domainPart.contains("..")) {
            return BookingValidationError.EMAIL_INVALID
        }
        return null
    }
}
