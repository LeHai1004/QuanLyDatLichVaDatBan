package com.ute.quanlydatban.util

import com.ute.quanlydatban.data.model.Booking
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val VIETNAM_TIME_ZONE: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
private val BOOKING_DATE_TIME_PATTERNS = listOf("dd/MM/yyyy HH:mm", "yyyy-MM-dd HH:mm", "d/M/yyyy H:m")

/**
 * Chuyển ngày và giờ đặt bàn sang epoch millis theo múi giờ Việt Nam (Asia/Ho_Chi_Minh).
 */
fun parseBookingDateTimeMillis(dateStr: String, timeStr: String): Long? {
    val cleanDate = dateStr.trim()
    val cleanTime = timeStr.trim()
    if (cleanDate.isBlank() || cleanTime.isBlank()) return null

    for (pattern in BOOKING_DATE_TIME_PATTERNS) {
        try {
            val sdf = SimpleDateFormat(pattern, Locale.ROOT).apply {
                timeZone = VIETNAM_TIME_ZONE
                isLenient = false
            }
            val parsed = sdf.parse("$cleanDate $cleanTime")
            if (parsed != null) {
                return parsed.time
            }
        } catch (_: Exception) {
            // Thử định dạng tiếp theo nếu chuỗi ngày giờ không khớp mẫu hiện tại.
        }
    }
    return null
}

/**
 * Kiểm tra lịch hẹn (ngày + giờ, múi giờ Việt Nam) đã quá thời gian đặt hay chưa.
 */
fun isBookingPastTime(
    dateStr: String,
    timeStr: String,
    nowMillis: Long = System.currentTimeMillis()
): Boolean {
    val scheduledMillis = parseBookingDateTimeMillis(dateStr, timeStr) ?: return false
    return nowMillis > scheduledMillis
}

/**
 * Kiểm tra đơn đặt bàn (ngày + giờ, múi giờ Việt Nam) đã quá giờ đặt hay chưa.
 */
fun isBookingOverdue(
    booking: Booking,
    nowMillis: Long = System.currentTimeMillis()
): Boolean = isBookingPastTime(booking.date, booking.time, nowMillis)
