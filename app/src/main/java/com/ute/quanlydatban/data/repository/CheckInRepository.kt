package com.ute.quanlydatban.data.repository

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.QrLocation
import com.ute.quanlydatban.data.model.Restaurant
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Các loại lỗi đặc thù khi check-in theo mô tả thẻ Trello
 */
sealed class CheckInException(message: String) : Exception(message) {
    object InvalidQr : CheckInException("Mã QR sai định dạng hoặc không phải mã vị trí check-in.")
    object WrongRestaurant : CheckInException("Không đúng quán đã đặt.")
    object NotConfirmed : CheckInException("Đơn đặt bàn chưa được xác nhận, không thể check-in.")
    object Expired : CheckInException("Đơn đặt bàn đã hết hạn, không thể check-in.")
    object NoShow : CheckInException("Đơn đặt bàn đã bị đánh dấu vắng mặt (No-show), không thể check-in.")
    object Cancelled : CheckInException("Đơn đặt bàn đã bị hủy, không thể check-in.")
    object AlreadyCheckedIn : CheckInException("Đơn đặt bàn này đã được check-in trước đó.")
    object BookingNotFound : CheckInException("Không tìm thấy thông tin đơn đặt bàn.")
    object NoBookingToday : CheckInException("NO_BOOKING_TODAY")
    object NotToday : CheckInException("CHECKIN_NOT_TODAY")
    object TooEarly : CheckInException("CHECKIN_TOO_EARLY")
    object TooLate : CheckInException("CHECKIN_TOO_LATE")
    class GeneralError(msg: String) : CheckInException(msg)
}

data class CheckInResultData(
    val booking: Booking,
    val qrLocation: QrLocation?
)

class CheckInRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {

    companion object {
        private const val TAG = "CheckInRepository"
        const val PREFIX_LOCATION = "BOOKTABLE_LOCATION:"
    }

    /**
     * Lấy thông tin đơn đặt bàn
     */
    fun getBooking(bookingId: String, onResult: (Result<Booking?>) -> Unit) {
        if (bookingId.isBlank()) {
            onResult(Result.failure(CheckInException.BookingNotFound))
            return
        }
        firestore.collection("bookings").document(bookingId).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    val booking = snapshot.toObject(Booking::class.java)?.copy(id = snapshot.id)
                    onResult(Result.success(booking))
                } else {
                    onResult(Result.failure(CheckInException.BookingNotFound))
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Lỗi đọc booking: ${e.message}", e)
                onResult(Result.failure(e))
            }
    }

    /**
     * Lấy thông tin nhà hàng
     */
    fun getRestaurant(restaurantId: String, onResult: (Result<Restaurant?>) -> Unit) {
        if (restaurantId.isBlank()) {
            onResult(Result.success(null))
            return
        }
        firestore.collection("restaurants").document(restaurantId).get()
            .addOnSuccessListener { snapshot ->
                val restaurant = snapshot.toObject(Restaurant::class.java)?.copy(id = snapshot.id)
                onResult(Result.success(restaurant))
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Lỗi đọc restaurant: ${e.message}", e)
                onResult(Result.failure(e))
            }
    }

    /**
     * Lấy thông tin bàn
     */
    fun getTable(restaurantId: String, tableId: String, onResult: (Result<DiningTable?>) -> Unit) {
        if (restaurantId.isBlank() || tableId.isBlank()) {
            onResult(Result.success(null))
            return
        }
        firestore.collection("restaurants").document(restaurantId)
            .collection("tables").document(tableId).get()
            .addOnSuccessListener { snapshot ->
                val table = snapshot.toObject(DiningTable::class.java)?.copy(id = snapshot.id)
                onResult(Result.success(table))
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Lỗi đọc table: ${e.message}", e)
                onResult(Result.failure(e))
            }
    }

    /**
     * Thực hiện check-in với mã QR quét được hoặc mã nhập thủ công.
     */
    fun checkIn(
        bookingId: String,
        expectedRestaurantId: String,
        qrRawContent: String,
        onResult: (Result<CheckInResultData>) -> Unit
    ) {
        val rawCode = qrRawContent.trim()
        if (rawCode.isBlank()) {
            onResult(Result.failure(CheckInException.InvalidQr))
            return
        }

        resolveQrLocation(rawCode) { locationResult ->
            locationResult.onFailure { onResult(Result.failure(it)) }
                .onSuccess { location ->
                    if (location == null || location.restaurantId.isBlank()) {
                        onResult(Result.failure(CheckInException.InvalidQr))
                        return@onSuccess
                    }
                    if (expectedRestaurantId.isNotBlank() && location.restaurantId != expectedRestaurantId) {
                        onResult(Result.failure(CheckInException.WrongRestaurant))
                        return@onSuccess
                    }

                    val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                    if (userId.isBlank()) {
                        onResult(Result.failure(CheckInException.BookingNotFound))
                        return@onSuccess
                    }
                    val completeCheckIn: (String) -> Unit = { targetBookingId ->
                        BookingRepository().checkInBooking(
                            targetBookingId,
                            userId,
                            location.restaurantId
                        ) { result ->
                            result.onSuccess { booking ->
                                onResult(Result.success(CheckInResultData(booking, location)))
                            }.onFailure { error ->
                                onResult(Result.failure(mapBookingError(error)))
                            }
                        }
                    }

                    if (bookingId.isNotBlank()) {
                        completeCheckIn(bookingId)
                    } else {
                        findTodayBooking(location.restaurantId) { result ->
                            result.onSuccess(completeCheckIn)
                                .onFailure { onResult(Result.failure(it)) }
                        }
                    }
                }
        }
    }

    private fun findTodayBooking(restaurantId: String, onResult: (Result<String>) -> Unit) {
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (userId.isBlank()) {
            onResult(Result.failure(CheckInException.BookingNotFound))
            return
        }
        val now = System.currentTimeMillis()
        val datePatterns = listOf("dd/MM/yyyy", "yyyy-MM-dd")
        val today = datePatterns.map { SimpleDateFormat(it, Locale.getDefault()).format(Date(now)) }
        firestore.collection("bookings").whereEqualTo("userId", userId).get()
            .addOnSuccessListener { snapshot ->
                val candidates = snapshot.documents.mapNotNull { document ->
                    document.toObject(Booking::class.java)?.copy(id = document.id)
                }.filter { booking ->
                    booking.restaurantId == restaurantId &&
                        booking.status == BookingStatus.CONFIRMED.name && booking.date in today
                }
                if (candidates.isEmpty()) {
                    onResult(Result.failure(CheckInException.NoBookingToday))
                    return@addOnSuccessListener
                }

                val scheduled = candidates.mapNotNull { booking ->
                    parseAppointmentTime(booking.date, booking.time)?.let { booking to it }
                }
                if (scheduled.isEmpty()) {
                    onResult(Result.failure(CheckInException.NoBookingToday))
                    return@addOnSuccessListener
                }
                val selected = scheduled.firstOrNull { (_, appointment) ->
                    now in appointment..(appointment + BookingRepository.NO_SHOW_GRACE_MS)
                } ?: scheduled.minByOrNull { (_, appointment) -> kotlin.math.abs(appointment - now) }
                if (selected == null) onResult(Result.failure(CheckInException.NoBookingToday))
                else onResult(Result.success(selected.first.id))
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Không thể tìm đơn check-in hôm nay", error)
                onResult(Result.failure(error))
            }
    }

    fun getTodayActiveBooking(onResult: (Result<Booking?>) -> Unit) {
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (userId.isBlank()) {
            onResult(Result.success(null))
            return
        }
        val today = listOf("dd/MM/yyyy", "yyyy-MM-dd").map { pattern ->
            SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
        }
        val activeStatuses = setOf(
            BookingStatus.CONFIRMED.name,
            BookingStatus.CHECKED_IN.name,
            BookingStatus.SERVING.name
        )
        firestore.collection("bookings").whereEqualTo("userId", userId).get()
            .addOnSuccessListener { snapshot ->
                val booking = snapshot.documents.mapNotNull { document ->
                    document.toObject(Booking::class.java)?.copy(id = document.id)
                }.filter { it.status in activeStatuses && it.date in today && it.tableId.isNotBlank() }
                    .sortedWith(
                        compareByDescending<Booking> {
                            it.status == BookingStatus.CHECKED_IN.name || it.status == BookingStatus.SERVING.name
                        }.thenByDescending { it.createdAt }
                    )
                    .firstOrNull()
                onResult(Result.success(booking))
            }
            .addOnFailureListener { onResult(Result.failure(it)) }
    }

    fun getActiveDiningBooking(onResult: (Result<Booking?>) -> Unit) {
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (userId.isBlank()) {
            onResult(Result.success(null))
            return
        }
        val activeStatuses = setOf(BookingStatus.CHECKED_IN.name, BookingStatus.SERVING.name)
        firestore.collection("bookings").whereEqualTo("userId", userId).get()
            .addOnSuccessListener { snapshot ->
                val booking = snapshot.documents.mapNotNull { document ->
                    document.toObject(Booking::class.java)?.copy(id = document.id)
                }.filter { it.status in activeStatuses && it.tableId.isNotBlank() }
                    .maxByOrNull { it.createdAt }
                onResult(Result.success(booking))
            }
            .addOnFailureListener { onResult(Result.failure(it)) }
    }

    private fun parseAppointmentTime(date: String, time: String): Long? {
        val formats = listOf("dd/MM/yyyy HH:mm", "yyyy-MM-dd HH:mm", "d/M/yyyy H:m")
        for (pattern in formats) {
            try {
                SimpleDateFormat(pattern, Locale.getDefault()).parse("$date $time")?.let { return it.time }
            } catch (_: Exception) {
                // Thử định dạng ngày giờ khác.
            }
        }
        return null
    }

    private fun mapBookingError(error: Throwable): Throwable = when (error.message) {
        BookingRepository.ERROR_BOOKING_STATUS_CONFLICT -> CheckInException.NotConfirmed
        BookingRepository.ERROR_CHECKIN_ALREADY_DONE -> CheckInException.AlreadyCheckedIn
        BookingRepository.ERROR_CHECKIN_EXPIRED -> CheckInException.Expired
        BookingRepository.ERROR_CHECKIN_NO_SHOW -> CheckInException.NoShow
        BookingRepository.ERROR_CHECKIN_CANCELLED -> CheckInException.Cancelled
        BookingRepository.ERROR_BOOKING_NOT_FOUND,
        BookingRepository.ERROR_CHECKIN_WRONG_USER -> CheckInException.BookingNotFound
        BookingRepository.ERROR_CHECKIN_WRONG_RESTAURANT -> CheckInException.WrongRestaurant
        BookingRepository.ERROR_CHECKIN_NOT_TODAY -> CheckInException.NotToday
        BookingRepository.ERROR_CHECKIN_TOO_EARLY -> CheckInException.TooEarly
        BookingRepository.ERROR_CHECKIN_TOO_LATE -> CheckInException.TooLate
        BookingRepository.ERROR_CHECKIN_INVALID_SCHEDULE -> CheckInException.InvalidQr
        else -> error
    }
    private fun resolveQrLocation(rawContent: String, onResolved: (Result<QrLocation?>) -> Unit) {
        val clean = if (rawContent.startsWith(PREFIX_LOCATION, ignoreCase = true)) {
            rawContent.substring(PREFIX_LOCATION.length).trim()
        } else {
            rawContent
        }
        val locationId = clean.substringAfterLast(':').trim()
        if (locationId.isBlank()) {
            onResolved(Result.failure(CheckInException.InvalidQr))
            return
        }

        firestore.collection("qrLocations").document(locationId).get()
            .addOnSuccessListener { document ->
                if (document.exists()) {
                    val location = document.toObject(QrLocation::class.java)?.copy(id = document.id)
                    onResolved(Result.success(location))
                } else {
                    firestore.collection("qrLocations").whereEqualTo("label", locationId).limit(1).get()
                        .addOnSuccessListener { query ->
                            if (query.isEmpty) {
                                onResolved(Result.failure(CheckInException.InvalidQr))
                            } else {
                                val match = query.documents.first()
                                onResolved(Result.success(match.toObject(QrLocation::class.java)?.copy(id = match.id)))
                            }
                        }
                        .addOnFailureListener { error -> onResolved(Result.failure(error)) }
                }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "QR location lookup failed", error)
                onResolved(Result.failure(error))
            }
    }
}
