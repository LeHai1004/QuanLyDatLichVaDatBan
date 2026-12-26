package com.ute.quanlydatban.util

import com.ute.quanlydatban.viewmodel.BookingWithDetails
import java.text.Normalizer
import java.util.Locale

object OwnerBookingFilter {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun normalizeVietnamese(text: String): String {
        val decomposed = Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase(Locale.ROOT)
    }

    fun filterBookings(
        bookings: List<BookingWithDetails>,
        nameQuery: String,
        dateFilter: String
    ): List<BookingWithDetails> {
        val normalizedQuery = normalizeVietnamese(nameQuery)
        val cleanDate = dateFilter.trim()

        if (normalizedQuery.isEmpty() && cleanDate.isEmpty()) {
            return bookings
        }

        return bookings.filter { item ->
            val matchesName = normalizedQuery.isEmpty() ||
                normalizeVietnamese(item.customerName).contains(normalizedQuery)
            val matchesDate = cleanDate.isEmpty() ||
                item.booking.date.trim() == cleanDate
            matchesName && matchesDate
        }
    }
}
