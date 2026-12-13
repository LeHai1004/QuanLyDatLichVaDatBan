package com.ute.quanlydatban.data.repository

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.Payment
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.util.isBookingPastTime
import com.ute.quanlydatban.util.parseBookingDateTimeMillis
import com.ute.quanlydatban.work.ReminderScheduler
import java.text.SimpleDateFormat
import java.util.Locale

class BookingRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) : BaseRepository<Booking>(firestore.collection("bookings"), Booking::class.java) {

    companion object {
        const val ROLE_CUSTOMER = "customer"
        const val ROLE_OWNER = "owner"
        const val BOOKING_HOLD_TIMEOUT_MS = 10 * 60 * 1000L // 10 phút giữ bàn
        const val NO_SHOW_GRACE_MS = 15 * 60 * 1000L // 15 phút dung sai
        const val REVIEW_WINDOW_MS = 7L * 24 * 60 * 60 * 1000L // 7 ngày
        const val DEFAULT_DEPOSIT_AMOUNT = 100_000L
        const val ERROR_INVALID_SCHEDULE = "INVALID_SCHEDULE"
        const val ERROR_TABLES_LOAD_FAILED = "TABLES_LOAD_FAILED"
        const val ERROR_SLOT_CONFLICT = "SLOT_CONFLICT"
        const val ERROR_BOOKING_INVALID = "BOOKING_INVALID"
        const val ERROR_BOOKING_ID_REQUIRED = "BOOKING_ID_REQUIRED"
        const val ERROR_BOOKING_NOT_FOUND = "BOOKING_NOT_FOUND"
        const val ERROR_BOOKING_STATUS_CONFLICT = "BOOKING_STATUS_CONFLICT"
        const val ERROR_BOOKING_ALREADY_FINISHED = "ALREADY_FINISHED"
        const val ERROR_BOOKING_CANCEL_NOT_ALLOWED = "CANNOT_CANCEL_CHECKED_IN"
        const val ERROR_BOOKING_CANNOT_MODIFY = "CANNOT_MODIFY_CHECKED_IN"
        const val ERROR_BOOKING_PAST_SCHEDULE = "PAST_APPOINTMENT_TIME"
        const val ERROR_BOOKING_OPERATION_FAILED = "BOOKING_OPERATION_FAILED"
        const val ERROR_BOOKING_RESOURCE_RELEASE_FAILED = "BOOKING_RESOURCE_RELEASE_FAILED"
        const val ERROR_VOUCHER_RELEASE_FAILED = "VOUCHER_RELEASE_FAILED"
        const val ERROR_BOOKING_REFUND_FAILED = "BOOKING_REFUND_FAILED"
        const val ERROR_CHECKIN_NOT_TODAY = "CHECKIN_NOT_TODAY"
        const val ERROR_CHECKIN_TOO_EARLY = "CHECKIN_TOO_EARLY"
        const val ERROR_CHECKIN_TOO_LATE = "CHECKIN_TOO_LATE"
        const val ERROR_CHECKIN_WRONG_USER = "CHECKIN_WRONG_USER"
        const val ERROR_CHECKIN_WRONG_RESTAURANT = "CHECKIN_WRONG_RESTAURANT"
        const val ERROR_CHECKIN_INVALID_SCHEDULE = "CHECKIN_INVALID_SCHEDULE"
        const val ERROR_CHECKIN_ALREADY_DONE = "CHECKIN_ALREADY_DONE"
        const val ERROR_CHECKIN_EXPIRED = "CHECKIN_EXPIRED"
        const val ERROR_CHECKIN_NO_SHOW = "CHECKIN_NO_SHOW"
        const val ERROR_CHECKIN_CANCELLED = "CHECKIN_CANCELLED"
        const val ERROR_CHECKIN_USE_CHECKIN_METHOD = "USE_CHECKIN_BOOKING_METHOD"
        private const val TAG = "BookingRepository"

        fun getSlotDocId(tableId: String, date: String, time: String): String {
            val cleanDate = date.replace("/", "-").trim()
            val cleanTime = time.replace(":", "-").trim()
            return "${tableId}_${cleanDate}_${cleanTime}"
        }
    }

    // Lấy thông tin nhà hàng cho màn đặt bàn
    fun getRestaurant(restaurantId: String, onResult: (Result<Restaurant?>) -> Unit) {
        if (restaurantId.isBlank()) {
            Log.e(TAG, "getRestaurant: restaurantId rỗng")
            onResult(Result.success(null))
            return
        }
        firestore.collection("restaurants").document(restaurantId).get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    onResult(Result.success(snapshot.toObject(Restaurant::class.java)))
                } else {
                    Log.e(TAG, "Không tìm thấy quán với id=$restaurantId")
                    onResult(Result.success(null))
                }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi getRestaurant($restaurantId): ${error.message}", error)
                onResult(Result.failure(error))
            }
    }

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
     * Lắng nghe danh sách đơn đặt bàn của quán theo thời gian thực (real-time)
     */
    fun listenBookingsForRestaurant(
        restaurantId: String,
        onChange: (Result<List<Booking>>) -> Unit
    ): com.google.firebase.firestore.ListenerRegistration {
        if (restaurantId.isBlank()) {
            onChange(Result.success(emptyList()))
            return collection.whereEqualTo("restaurantId", "__NONE__").addSnapshotListener { _, _ -> }
        }

        return collection
            .whereEqualTo("restaurantId", restaurantId)
            .addSnapshotListener { snap, error ->
                when {
                    error != null -> {
                        Log.e(TAG, "Lỗi listenBookingsForRestaurant($restaurantId): ${error.message}", error)
                        onChange(Result.failure(error))
                    }
                    snap != null -> {
                        val list = snap.documents.map { doc ->
                            val b = doc.toObject(Booking::class.java) ?: Booking()
                            b.copy(id = doc.id)
                        }
                        onChange(Result.success(list))
                    }
                }
            }
    }

    /**
     * Lấy các đơn hàng hoạt động của khách (status = CONFIRMED hoặc CHECKED_IN)
     */
    fun getActiveBookingsForCustomer(
        userId: String,
        onResult: (Result<List<Booking>>) -> Unit
    ) {
        if (userId.isBlank()) {
            onResult(Result.success(emptyList()))
            return
        }

        val activeStatuses = listOf(BookingStatus.CONFIRMED.name, BookingStatus.CHECKED_IN.name)

        collection
            .whereEqualTo("userId", userId)
            .get()
            .addOnSuccessListener { snapshot ->
                val bookings = snapshot.toObjects(Booking::class.java).filter { b ->
                    activeStatuses.contains(b.status)
                }.sortedByDescending { it.createdAt }
                onResult(Result.success(bookings))
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi getActiveBookingsForCustomer: ${error.message}", error)
                onResult(Result.failure(error))
            }
    }

    fun observeActiveBookingsForCustomer(
        userId: String,
        onResult: (List<Booking>) -> Unit,
        onError: (Exception) -> Unit
    ): com.google.firebase.firestore.ListenerRegistration {
        if (userId.isBlank()) {
            onResult(emptyList())
            return collection.whereEqualTo("userId", "__NONE__").addSnapshotListener { _, _ -> }
        }

        val activeStatuses = listOf(BookingStatus.CONFIRMED.name, BookingStatus.CHECKED_IN.name)

        return collection
            .whereEqualTo("userId", userId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e(TAG, "Lỗi observeActiveBookingsForCustomer: ${error.message}", error)
                    onError(error)
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    val bookings = snapshot.documents.mapNotNull { doc ->
                        doc.toObject(Booking::class.java)?.copy(id = doc.id)
                    }.filter { b ->
                        activeStatuses.contains(b.status)
                    }.sortedByDescending { it.createdAt }
                    onResult(bookings)
                }
            }
    }

    fun observeBooking(
        bookingId: String,
        onChange: (Booking?) -> Unit,
        onError: (Exception) -> Unit
    ): com.google.firebase.firestore.ListenerRegistration {
        if (bookingId.isBlank()) {
            onChange(null)
            return collection.whereEqualTo("id", "__NONE__").addSnapshotListener { _, _ -> }
        }
        return collection.document(bookingId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    Log.e(TAG, "observeBooking error: ${error.message}", error)
                    onError(error)
                    return@addSnapshotListener
                }
                val booking = snapshot?.toObject(Booking::class.java)?.copy(id = snapshot.id)
                onChange(booking)
            }
    }

    // Lấy danh sách bàn theo quán và tự động giải phóng các bàn giữ chỗ quá 10 phút
    fun getTables(
        restaurantId: String,
        date: String,
        time: String,
        onResult: (Result<List<DiningTable>>) -> Unit
    ) {
        if (restaurantId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_INVALID)))
            return
        }
        if (!isValidSlotCriteria(date, time)) {
            onResult(Result.failure(IllegalArgumentException(ERROR_INVALID_SCHEDULE)))
            return
        }

        cleanupExpiredBookings(restaurantId) { cleanupResult ->
            cleanupResult.onSuccess {
                firestore.collection("restaurants").document(restaurantId)
                    .collection("tables")
                    .get()
                    .addOnSuccessListener { snapshot ->
                        val tables = snapshot.documents.mapNotNull { doc ->
                            doc.toObject(DiningTable::class.java)?.copy(id = doc.id)
                        }
                        loadAvailableTables(restaurantId, date, time, tables, onResult)
                    }
                    .addOnFailureListener { error ->
                        Log.e(TAG, "getTables failed: ${error.message}", error)
                        onResult(Result.failure(IllegalStateException(ERROR_TABLES_LOAD_FAILED, error)))
                    }
            }.onFailure { error ->
                onResult(Result.failure(IllegalStateException(ERROR_TABLES_LOAD_FAILED, error)))
            }
        }
    }

    fun observeTables(
        restaurantId: String,
        date: String,
        time: String,
        onChange: (List<DiningTable>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        if (restaurantId.isBlank()) {
            onError(IllegalArgumentException(ERROR_BOOKING_INVALID))
            return noOpListener()
        }
        if (!isValidSlotCriteria(date, time)) {
            onError(IllegalArgumentException(ERROR_INVALID_SCHEDULE))
            return noOpListener()
        }

        val tablesRef = firestore.collection("restaurants").document(restaurantId).collection("tables")
        var removed = false
        var tablesListener: ListenerRegistration? = null
        cleanupExpiredBookings(restaurantId) { cleanupResult ->
            cleanupResult.onSuccess {
                if (!removed) {
                    tablesListener = tablesRef.addSnapshotListener { snapshot, error ->
                        if (error != null) {
                            Log.e(TAG, "observeTables error: ${error.message}", error)
                            onError(error)
                            return@addSnapshotListener
                        }
                        if (snapshot != null) {
                            val tables = snapshot.documents.mapNotNull { doc ->
                                doc.toObject(DiningTable::class.java)?.copy(id = doc.id)
                            }
                            loadAvailableTables(restaurantId, date, time, tables) { result ->
                                result.onSuccess(onChange)
                                    .onFailure { queryError ->
                                        onError(queryError as? Exception ?: IllegalStateException(queryError))
                                    }
                            }
                        } else {
                            onError(IllegalStateException(ERROR_TABLES_LOAD_FAILED))
                        }
                    }
                }
            }.onFailure { error ->
                if (!removed) {
                    onError(error as? Exception ?: IllegalStateException(error))
                }
            }
        }

        return object : ListenerRegistration {
            override fun remove() {
                removed = true
                tablesListener?.remove()
                tablesListener = null
            }
        }
    }

    private fun noOpListener(): ListenerRegistration = object : ListenerRegistration {
        override fun remove() = Unit
    }

    private fun loadAvailableTables(
        restaurantId: String,
        date: String,
        time: String,
        tables: List<DiningTable>,
        onResult: (Result<List<DiningTable>>) -> Unit
    ) {
        firestore.collection("tableSlots")
            .whereEqualTo("restaurantId", restaurantId)
            .whereEqualTo("date", date)
            .whereEqualTo("time", time)
            .whereEqualTo("status", "booked")
            .get()
            .addOnSuccessListener { slotSnapshot ->
                getOwnActivePendingBookings(
                    userId = FirebaseAuth.getInstance().currentUser?.uid ?: "guest",
                    restaurantId = restaurantId,
                    date = date,
                    time = time
                ) { pendingResult ->
                    pendingResult.onSuccess { ownBookings ->
                        val ownBookingIds = ownBookings.map { it.id }.toSet()
                        onResult(
                            Result.success(applySlotAvailability(tables, slotSnapshot.documents, ownBookingIds))
                        )
                    }.onFailure { error ->
                        Log.e(TAG, "loadAvailableTables pending query failed: ${error.message}", error)
                        onResult(Result.failure(IllegalStateException(ERROR_TABLES_LOAD_FAILED, error)))
                    }
                }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "loadAvailableTables slot query failed: ${error.message}", error)
                onResult(Result.failure(IllegalStateException(ERROR_TABLES_LOAD_FAILED, error)))
            }
    }

    fun findOwnPendingBookingForSlot(
        userId: String,
        restaurantId: String,
        date: String,
        time: String,
        tableId: String,
        onResult: (Result<Booking?>) -> Unit
    ) {
        getOwnActivePendingBookings(userId, restaurantId, date, time) { result ->
            result.onSuccess { bookings ->
                onResult(Result.success(bookings.filter { it.tableId == tableId }.maxByOrNull { it.createdAt }))
            }.onFailure { error ->
                onResult(Result.failure(error))
            }
        }
    }

    private fun getOwnActivePendingBookings(
        userId: String,
        restaurantId: String,
        date: String,
        time: String,
        onResult: (Result<List<Booking>>) -> Unit
    ) {
        if (userId.isBlank()) {
            onResult(Result.success(emptyList()))
            return
        }

        val activeThreshold = System.currentTimeMillis() - BOOKING_HOLD_TIMEOUT_MS
        collection.whereEqualTo("userId", userId).get()
            .addOnSuccessListener { snapshot ->
                val bookings = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(Booking::class.java)?.copy(id = doc.id)
                }.filter { booking ->
                    booking.status == BookingStatus.PENDING.name &&
                        booking.restaurantId == restaurantId &&
                        booking.date == date &&
                        booking.time == time &&
                        booking.createdAt > activeThreshold
                }
                onResult(Result.success(bookings))
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi tải booking PENDING của khách: ${error.message}", error)
                onResult(Result.failure(error))
            }
    }

    private fun applySlotAvailability(
        tables: List<DiningTable>,
        slots: List<DocumentSnapshot>,
        ownPendingBookingIds: Set<String>
    ): List<DiningTable> {
        val expiredThreshold = System.currentTimeMillis() - BOOKING_HOLD_TIMEOUT_MS
        val bookedTableIds = slots.filter { slot ->
            val createdAt = slot.getLong("createdAt") ?: 0L
            val bookingId = slot.getString("bookingId")
            (createdAt <= 0L || createdAt > expiredThreshold) &&
                (bookingId.isNullOrBlank() || bookingId !in ownPendingBookingIds)
        }.mapNotNull { it.getString("tableId") }.toSet()

        return tables.map { table ->
            when {
                table.id in bookedTableIds -> table.copy(status = "booked")
                table.status == "booked" -> table.copy(status = "available")
                else -> table
            }
        }
    }

    private fun isValidSlotCriteria(date: String, time: String): Boolean {
        val datePattern = when {
            Regex("\\d{2}/\\d{2}/\\d{4}").matches(date) -> "dd/MM/yyyy"
            Regex("\\d{4}-\\d{2}-\\d{2}").matches(date) -> "yyyy-MM-dd"
            else -> return false
        }
        val validDate = try {
            SimpleDateFormat(datePattern, Locale.ROOT).apply { isLenient = false }.parse(date) != null
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: java.text.ParseException) {
            false
        }
        if (!validDate || !Regex("\\d{2}:\\d{2}").matches(time)) return false
        val timeParts = time.split(":")
        val hour = timeParts[0].toIntOrNull() ?: return false
        val minute = timeParts[1].toIntOrNull() ?: return false
        return hour in 0..23 && minute in 0..59
    }

    private fun normalizeBookingError(error: Throwable): Exception {
        val message = error.message.orEmpty()
        val knownCodes = setOf(
            ERROR_INVALID_SCHEDULE,
            ERROR_SLOT_CONFLICT,
            ERROR_BOOKING_INVALID,
            ERROR_BOOKING_ID_REQUIRED,
            ERROR_BOOKING_NOT_FOUND,
            ERROR_BOOKING_STATUS_CONFLICT,
            ERROR_BOOKING_ALREADY_FINISHED,
            ERROR_BOOKING_CANCEL_NOT_ALLOWED,
            ERROR_BOOKING_CANNOT_MODIFY,
            ERROR_BOOKING_PAST_SCHEDULE,
            ERROR_BOOKING_RESOURCE_RELEASE_FAILED,
            ERROR_VOUCHER_RELEASE_FAILED,
            ERROR_BOOKING_REFUND_FAILED
        )
        return if (message in knownCodes ||
            message.startsWith("${ERROR_BOOKING_STATUS_CONFLICT}:")
        ) {
            error as? Exception ?: IllegalStateException(message, error)
        } else {
            IllegalStateException(ERROR_BOOKING_OPERATION_FAILED, error)
        }
    }

    // Giải phóng bàn cho các đơn quá 10 phút chưa hoàn tất cọc
    private fun cleanupExpiredBookings(
        restaurantId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        val now = System.currentTimeMillis()
        val expiredThreshold = now - BOOKING_HOLD_TIMEOUT_MS

        cleanupNoShowBookings(restaurantId = restaurantId)

        collection
            .whereEqualTo("restaurantId", restaurantId)
            .whereEqualTo("status", BookingStatus.PENDING.name)
            .get()
            .addOnSuccessListener { snapshot ->
                val expiredBookings = snapshot.documents.mapNotNull { doc ->
                    doc.toObject(Booking::class.java)?.copy(id = doc.id)
                }.filter { it.createdAt in 1..expiredThreshold }
                if (expiredBookings.isEmpty()) {
                    onResult(Result.success(Unit))
                    return@addOnSuccessListener
                }

                val lock = Any()
                var remaining = expiredBookings.size
                var firstError: Exception? = null
                expiredBookings.forEach { booking ->
                    updateBookingStatus(booking.id, BookingStatus.EXPIRED) { result ->
                        val failure = result.exceptionOrNull()?.let {
                            it as? Exception ?: IllegalStateException(it)
                        }
                        val completedResult = synchronized(lock) {
                            if (failure != null && firstError == null) firstError = failure
                            remaining -= 1
                            if (remaining == 0) {
                                firstError?.let { Result.failure<Unit>(it) } ?: Result.success(Unit)
                            } else {
                                null
                            }
                        }
                        if (result.isSuccess) {
                            Log.i(TAG, "Đã hủy đơn hết hạn #${booking.id} và trả bàn ${booking.tableId}")
                        } else {
                            Log.e(TAG, "Không thể dọn đơn hết hạn #${booking.id}: ${failure?.message}", failure)
                        }
                        completedResult?.let(onResult)
                    }
                }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi cleanupExpiredBookings: ${error.message}", error)
                onResult(Result.failure(IllegalStateException(ERROR_TABLES_LOAD_FAILED, error)))
            }
    }

    // Đổi trạng thái đơn đặt bàn qua máy trạng thái BookingStatus
    fun updateBookingStatus(
        bookingId: String,
        nextStatus: BookingStatus,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (nextStatus == BookingStatus.CHECKED_IN) {
            onResult(Result.failure(IllegalArgumentException(ERROR_CHECKIN_USE_CHECKIN_METHOD)))
            return
        }
        if (bookingId.isBlank()) {
            val err = IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)
            Log.e(TAG, err.message ?: "")
            onResult(Result.failure(err))
            return
        }

        collection.document(bookingId).get()
            .addOnSuccessListener { snapshot ->
                val booking = snapshot.toObject(Booking::class.java)
                if (booking == null) {
                    val err = IllegalStateException(ERROR_BOOKING_NOT_FOUND)
                    Log.e(TAG, err.message ?: "")
                    onResult(Result.failure(err))
                    return@addOnSuccessListener
                }

                val currentStatus = BookingStatus.from(booking.status)
                if (!currentStatus.canTransitionTo(nextStatus)) {
                    val err = IllegalStateException(ERROR_BOOKING_STATUS_CONFLICT)
                    Log.e(TAG, err.message ?: "")
                    onResult(Result.failure(err))
                    return@addOnSuccessListener
                }

                val dateStr = snapshot.getString("date").orEmpty().ifEmpty { booking.date }
                val timeStr = snapshot.getString("time").orEmpty().ifEmpty { booking.time }
                if (nextStatus == BookingStatus.CONFIRMED && isBookingPastTime(dateStr, timeStr)) {
                    val err = IllegalStateException(ERROR_BOOKING_PAST_SCHEDULE)
                    Log.e(TAG, err.message ?: "")
                    onResult(Result.failure(err))
                    return@addOnSuccessListener
                }

                val updatedBooking = booking.copy(
                    id = bookingId,
                    userId = snapshot.getString("userId").orEmpty().ifEmpty { booking.userId },
                    restaurantId = snapshot.getString("restaurantId").orEmpty().ifEmpty { booking.restaurantId },
                    status = nextStatus.name
                )

                collection.document(bookingId).update("status", nextStatus.name)
                    .addOnSuccessListener {
                        Log.e("NotiEvent", "updateBookingStatus success -> bookingId: $bookingId, nextStatus: ${nextStatus.name}")
                        NotificationRepository().createEventNotification(updatedBooking, nextStatus)

                        if (nextStatus == BookingStatus.CONFIRMED) {
                            ReminderScheduler.scheduleReminder(updatedBooking)
                        } else if (nextStatus == BookingStatus.CANCELLED ||
                            nextStatus == BookingStatus.REJECTED ||
                            nextStatus == BookingStatus.EXPIRED ||
                            nextStatus == BookingStatus.NO_SHOW
                        ) {
                            ReminderScheduler.cancelReminder(bookingId)
                        }

                        // Khi đơn kết thúc, dọn khóa bàn và voucher trước khi báo hoàn tất.
                        if (nextStatus == BookingStatus.EXPIRED ||
                            nextStatus == BookingStatus.CANCELLED ||
                            nextStatus == BookingStatus.REJECTED ||
                            nextStatus == BookingStatus.NO_SHOW
                        ) {
                            releaseTerminalBookingResources(updatedBooking, onResult)
                        } else {
                            onResult(Result.success(Unit))
                        }
                    }
                    .addOnFailureListener { error ->
                        Log.e(TAG, "Lỗi updateBookingStatus: ${error.message}", error)
                        onResult(Result.failure(normalizeBookingError(error)))
                    }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi đọc booking để cập nhật trạng thái: ${error.message}", error)
                onResult(Result.failure(normalizeBookingError(error)))
            }
    }

    private fun releaseTerminalBookingResources(
        booking: Booking,
        onResult: (Result<Unit>) -> Unit
    ) {
        val tasks = mutableListOf<Task<*>>()
        if (booking.restaurantId.isNotBlank() && booking.tableId.isNotBlank()) {
            tasks += firestore.collection("restaurants").document(booking.restaurantId)
                .collection("tables").document(booking.tableId)
                .update("status", "available")
        }
        if (booking.tableId.isNotBlank() && booking.date.isNotBlank() && booking.time.isNotBlank()) {
            val slotId = getSlotDocId(booking.tableId, booking.date, booking.time)
            tasks += firestore.collection("tableSlots").document(slotId).delete()
        }

        val finish = { resourceError: Exception? ->
            VoucherRepository(firestore).releaseVoucher(booking.id) { voucherResult ->
                when {
                    resourceError != null -> onResult(
                        Result.failure(IllegalStateException(ERROR_BOOKING_RESOURCE_RELEASE_FAILED, resourceError))
                    )
                    voucherResult.isFailure -> onResult(
                        Result.failure(
                            IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, voucherResult.exceptionOrNull())
                        )
                    )
                    else -> onResult(Result.success(Unit))
                }
            }
        }

        if (tasks.isEmpty()) {
            finish(null)
            return
        }
        Tasks.whenAll(tasks)
            .addOnSuccessListener { finish(null) }
            .addOnFailureListener { finish(it) }
    }

    // Tạo đơn đặt bàn với Firestore Transaction để chống đặt trùng bàn theo khung giờ
    fun createBookingWithTransaction(
        booking: Booking,
        onResult: (Result<Booking>) -> Unit
    ) {
        if (booking.restaurantId.isBlank() || booking.tableId.isBlank() || booking.date.isBlank() || booking.time.isBlank()) {
            val err = IllegalArgumentException(ERROR_BOOKING_INVALID)
            Log.e(TAG, err.message ?: "")
            onResult(Result.failure(err))
            return
        }
        if (!isValidSlotCriteria(booking.date, booking.time)) {
            onResult(Result.failure(IllegalArgumentException(ERROR_INVALID_SCHEDULE)))
            return
        }

        val slotId = getSlotDocId(booking.tableId, booking.date, booking.time)
        val slotRef = firestore.collection("tableSlots").document(slotId)
        val bookingId = booking.id.ifEmpty { collection.document().id }
        val bookingRef = collection.document(bookingId)

        firestore.runTransaction { transaction ->
            val slotSnap = transaction.get(slotRef)
            if (slotSnap.exists() && slotSnap.getString("status") == "booked") {
                throw IllegalStateException(ERROR_SLOT_CONFLICT)
            }

            val now = System.currentTimeMillis()
            val finalBooking = booking.copy(
                id = bookingId,
                inviteCode = booking.inviteCode.ifBlank { "INVITE-${bookingId.uppercase(Locale.ROOT)}" },
                status = BookingStatus.PENDING.name,
                createdAt = now
            )

            val slotData = mapOf(
                "id" to slotId,
                "bookingId" to bookingId,
                "restaurantId" to booking.restaurantId,
                "tableId" to booking.tableId,
                "date" to booking.date,
                "time" to booking.time,
                "status" to "booked",
                "createdAt" to now
            )

            transaction.set(slotRef, slotData)
            transaction.set(bookingRef, finalBooking)
            finalBooking
        }.addOnSuccessListener { createdBooking ->
            onResult(Result.success(createdBooking))
        }.addOnFailureListener { error ->
            Log.e(TAG, "Lỗi transaction createBooking: ${error.message}", error)
            onResult(Result.failure(normalizeBookingError(error)))
        }
    }

    fun saveVoucherId(bookingId: String, voucherId: String, onResult: (Result<Unit>) -> Unit) {
        if (bookingId.isBlank() || voucherId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }
        update(bookingId, mapOf("voucherId" to voucherId), onResult)
    }

    fun saveVoucherDetails(
        bookingId: String,
        voucherId: String,
        discountAmount: Long,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (bookingId.isBlank() || voucherId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }
        update(
            bookingId,
            mapOf(
                "voucherId" to voucherId,
                "voucherDiscountAmount" to discountAmount.coerceAtLeast(0L)
            ),
            onResult
        )
    }

    fun checkInBooking(
        bookingId: String,
        userId: String,
        expectedRestaurantId: String,
        onResult: (Result<Booking>) -> Unit
    ) {
        if (bookingId.isBlank() || userId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }

        val bookingRef = collection.document(bookingId)
        firestore.runTransaction { transaction ->
            val snapshot = transaction.get(bookingRef)
            val booking = snapshot.toObject(Booking::class.java)
                ?: throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
            if (booking.userId != userId) throw IllegalStateException(ERROR_CHECKIN_WRONG_USER)
            if (booking.restaurantId != expectedRestaurantId) {
                throw IllegalStateException(ERROR_CHECKIN_WRONG_RESTAURANT)
            }

            val currentStatus = BookingStatus.from(booking.status)
            when (currentStatus) {
                BookingStatus.CHECKED_IN -> throw IllegalStateException(ERROR_CHECKIN_ALREADY_DONE)
                BookingStatus.EXPIRED -> throw IllegalStateException(ERROR_CHECKIN_EXPIRED)
                BookingStatus.NO_SHOW -> throw IllegalStateException(ERROR_CHECKIN_NO_SHOW)
                BookingStatus.CANCELLED, BookingStatus.REJECTED -> throw IllegalStateException(ERROR_CHECKIN_CANCELLED)
                BookingStatus.CONFIRMED -> Unit
                else -> throw IllegalStateException(ERROR_BOOKING_STATUS_CONFLICT)
            }

            val todayFormats = listOf("dd/MM/yyyy", "yyyy-MM-dd")
            val today = todayFormats.map { pattern ->
                SimpleDateFormat(pattern, Locale.getDefault()).format(java.util.Date())
            }
            if (booking.date !in today) throw IllegalStateException(ERROR_CHECKIN_NOT_TODAY)

            val appointmentTime = parseAppointmentTime(booking.date, booking.time)
                ?: throw IllegalStateException(ERROR_CHECKIN_INVALID_SCHEDULE)
            val now = System.currentTimeMillis()
            if (now < appointmentTime) throw IllegalStateException(ERROR_CHECKIN_TOO_EARLY)
            if (now > appointmentTime + NO_SHOW_GRACE_MS) {
                throw IllegalStateException(ERROR_CHECKIN_TOO_LATE)
            }
            if (!currentStatus.canTransitionTo(BookingStatus.CHECKED_IN)) {
                throw IllegalStateException(ERROR_BOOKING_STATUS_CONFLICT)
            }

            transaction.update(
                bookingRef,
                mapOf(
                    "status" to BookingStatus.CHECKED_IN.name,
                    "checkedInAt" to now
                )
            )
            booking.copy(id = snapshot.id, status = BookingStatus.CHECKED_IN.name, checkedInAt = now)
        }.addOnSuccessListener { booking ->
            onResult(Result.success(booking))
        }.addOnFailureListener { error ->
            Log.e(TAG, "Lỗi check-in booking $bookingId", error)
            onResult(Result.failure(error))
        }
    }

    /**
     * Xác nhận đơn đặt bàn (WAITING -> CONFIRMED) dùng transaction chống race condition
     */
    fun confirmBookingByOwner(
        bookingId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (bookingId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }

        val bookingRef = collection.document(bookingId)
        var capturedBooking: Booking? = null

        firestore.runTransaction { transaction ->
            val snapshot = transaction.get(bookingRef)
            if (!snapshot.exists()) {
                throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
            }

            val currentStatusStr = snapshot.getString("status") ?: BookingStatus.PENDING.name
            val currentStatus = BookingStatus.from(currentStatusStr)

            if (!currentStatus.canTransitionTo(BookingStatus.CONFIRMED)) {
                throw IllegalStateException("${ERROR_BOOKING_STATUS_CONFLICT}:$currentStatusStr")
            }

            val bookingObj = snapshot.toObject(Booking::class.java) ?: Booking(id = bookingId)
            val dateStr = snapshot.getString("date").orEmpty().ifEmpty { bookingObj.date }
            val timeStr = snapshot.getString("time").orEmpty().ifEmpty { bookingObj.time }
            if (isBookingPastTime(dateStr, timeStr)) {
                throw IllegalStateException(ERROR_BOOKING_PAST_SCHEDULE)
            }
            capturedBooking = bookingObj.copy(
                id = bookingId,
                userId = snapshot.getString("userId").orEmpty().ifEmpty { bookingObj.userId },
                restaurantId = snapshot.getString("restaurantId").orEmpty().ifEmpty { bookingObj.restaurantId },
                status = BookingStatus.CONFIRMED.name
            )

            transaction.update(bookingRef, "status", BookingStatus.CONFIRMED.name)
            null
        }.addOnSuccessListener {
            val bookingToNotify = capturedBooking ?: Booking(id = bookingId, status = BookingStatus.CONFIRMED.name)
            Log.e("NotiEvent", "confirmBookingByOwner success -> bookingId: $bookingId, userId: ${bookingToNotify.userId}")
            NotificationRepository().createEventNotification(bookingToNotify, BookingStatus.CONFIRMED)
            ReminderScheduler.scheduleReminder(bookingToNotify)
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e(TAG, "Lỗi confirmBookingByOwner: ${error.message}", error)
            onResult(Result.failure(normalizeBookingError(error)))
        }
    }

    /**
     * Từ chối đơn đặt bàn (WAITING -> REJECTED)
     * Trả bàn về available và tạo bản ghi hoàn cọc (refund) trong collection payments
     */
    fun rejectBookingByOwner(
        bookingId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (bookingId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }

        val bookingRef = collection.document(bookingId)
        var capturedBooking: Booking? = null

        firestore.runTransaction { transaction ->
            val snapshot = transaction.get(bookingRef)
            if (!snapshot.exists()) {
                throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
            }

            val currentStatusStr = snapshot.getString("status") ?: BookingStatus.PENDING.name
            val currentStatus = BookingStatus.from(currentStatusStr)

            if (!currentStatus.canTransitionTo(BookingStatus.REJECTED)) {
                throw IllegalStateException("${ERROR_BOOKING_STATUS_CONFLICT}:$currentStatusStr")
            }

            val restaurantId = snapshot.getString("restaurantId").orEmpty()
            val tableId = snapshot.getString("tableId").orEmpty()
            val userId = snapshot.getString("userId").orEmpty()
            val depositAmount = snapshot.getLong("depositAmount") ?: 100_000L

            val bookingObj = snapshot.toObject(Booking::class.java) ?: Booking(id = bookingId)
            capturedBooking = bookingObj.copy(
                id = bookingId,
                userId = userId.ifEmpty { bookingObj.userId },
                restaurantId = restaurantId.ifEmpty { bookingObj.restaurantId },
                status = BookingStatus.REJECTED.name
            )

            // 1. Đổi trạng thái booking thành REJECTED
            transaction.update(bookingRef, "status", BookingStatus.REJECTED.name)

            // 2. Trả bàn về trạng thái available và xóa slot khóa
            if (restaurantId.isNotBlank() && tableId.isNotBlank()) {
                val tableRef = firestore.collection("restaurants").document(restaurantId)
                    .collection("tables").document(tableId)
                transaction.update(tableRef, "status", "available")
            }

            if (tableId.isNotBlank() && bookingObj.date.isNotBlank() && bookingObj.time.isNotBlank()) {
                val slotId = getSlotDocId(tableId, bookingObj.date, bookingObj.time)
                transaction.delete(firestore.collection("tableSlots").document(slotId))
            }

            // 4. Tạo bản ghi hoàn cọc (refund)
            val refundPaymentId = "PAY_${bookingId}_REFUND"
            val refundRef = firestore.collection("payments").document(refundPaymentId)
            val refundPayment = com.ute.quanlydatban.data.model.Payment(
                id = refundPaymentId,
                bookingId = bookingId,
                userId = userId,
                type = "refund",
                amount = depositAmount,
                method = "vietqr",
                status = "completed",
                paidAt = System.currentTimeMillis()
            )
            transaction.set(refundRef, refundPayment)
            null
        }.addOnSuccessListener {
            val bookingToNotify = capturedBooking ?: Booking(id = bookingId, status = BookingStatus.REJECTED.name)
            Log.e("NotiEvent", "rejectBookingByOwner success -> bookingId: $bookingId, userId: ${bookingToNotify.userId}")
            NotificationRepository().createEventNotification(bookingToNotify, BookingStatus.REJECTED)
            ReminderScheduler.cancelReminder(bookingId)
            VoucherRepository(firestore).releaseVoucher(bookingId) { result ->
                if (result.isSuccess) {
                    onResult(Result.success(Unit))
                } else {
                    onResult(
                        Result.failure(
                            IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, result.exceptionOrNull())
                        )
                    )
                }
            }
        }.addOnFailureListener { error ->
            Log.e(TAG, "Lỗi rejectBookingByOwner: ${error.message}", error)
            onResult(Result.failure(normalizeBookingError(error)))
        }
    }

    /**
     * Khách hàng hủy đơn đặt bàn:
     * - Áp dụng cho đơn PENDING, WAITING, CONFIRMED
     * - Chặn hủy nếu đơn đã CHECKED_IN, SERVING hoặc quá thời gian hẹn
     * - Trả bàn về trạng thái available
     * - Đổi trạng thái booking thành CANCELLED
     * - Cập nhật trạng thái hoàn tiền cọc trong collection payments
     */
    fun cancelBookingByCustomer(
        bookingId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (bookingId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }

        get(bookingId) { bookingResult ->
            bookingResult.onFailure { error ->
                Log.e(TAG, "Lỗi đọc booking trước khi hủy: ${error.message}", error)
                onResult(Result.failure(normalizeBookingError(error)))
            }
            bookingResult.onSuccess { booking ->
                if (booking == null) {
                    onResult(Result.failure(IllegalStateException(ERROR_BOOKING_NOT_FOUND)))
                    return@onSuccess
                }

                val currentStatus = BookingStatus.from(booking.status)
                if (currentStatus == BookingStatus.CHECKED_IN || currentStatus == BookingStatus.SERVING) {
                    onResult(Result.failure(IllegalStateException(ERROR_BOOKING_CANCEL_NOT_ALLOWED)))
                    return@onSuccess
                }
                if (currentStatus == BookingStatus.CANCELLED ||
                    currentStatus == BookingStatus.REJECTED ||
                    currentStatus == BookingStatus.EXPIRED ||
                    currentStatus == BookingStatus.NO_SHOW ||
                    currentStatus == BookingStatus.COMPLETED
                ) {
                    onResult(Result.failure(IllegalStateException(ERROR_BOOKING_ALREADY_FINISHED)))
                    return@onSuccess
                }
                if (isPastSchedule(booking.date, booking.time)) {
                    onResult(Result.failure(IllegalStateException(ERROR_BOOKING_PAST_SCHEDULE)))
                    return@onSuccess
                }

                updateBookingStatus(bookingId, BookingStatus.CANCELLED) { statusResult ->
                    statusResult.onFailure { error ->
                        onResult(Result.failure(error))
                    }
                    statusResult.onSuccess {
                        val refundPaymentId = "PAY_${bookingId}_REFUND"
                        val refundPayment = Payment(
                            id = refundPaymentId,
                            bookingId = bookingId,
                            userId = booking.userId,
                            type = "refund",
                            amount = booking.depositAmount,
                            method = "vietqr",
                            status = "completed",
                            paidAt = System.currentTimeMillis()
                        )

                        firestore.collection("payments").document(refundPaymentId)
                            .set(refundPayment)
                            .addOnSuccessListener {
                                firestore.collection("payments")
                                    .whereEqualTo("bookingId", bookingId)
                                    .whereEqualTo("type", "deposit")
                                    .get()
                                    .addOnSuccessListener { paymentSnapshot ->
                                        val updates = paymentSnapshot.documents.map {
                                            it.reference.update("status", "refunded")
                                        }
                                        Tasks.whenAll(updates)
                                            .addOnSuccessListener {
                                                Log.i(TAG, "Khách đã hủy thành công đơn #$bookingId")
                                                onResult(Result.success(Unit))
                                            }
                                            .addOnFailureListener { error ->
                                                Log.e(TAG, "Lỗi cập nhật trạng thái hoàn cọc: ${error.message}", error)
                                                onResult(
                                                    Result.failure(
                                                        IllegalStateException(ERROR_BOOKING_REFUND_FAILED, error)
                                                    )
                                                )
                                            }
                                    }
                                    .addOnFailureListener { error ->
                                        Log.e(TAG, "Lỗi tìm khoản cọc cần hoàn: ${error.message}", error)
                                        onResult(
                                            Result.failure(
                                                IllegalStateException(ERROR_BOOKING_REFUND_FAILED, error)
                                            )
                                        )
                                    }
                            }
                            .addOnFailureListener { error ->
                                Log.e(TAG, "Lỗi ghi khoản hoàn cọc: ${error.message}", error)
                                onResult(
                                    Result.failure(
                                        IllegalStateException(ERROR_BOOKING_REFUND_FAILED, error)
                                    )
                                )
                            }
                    }
                }
            }
        }
    }

    /**
     * Khách hàng đổi ngày, giờ hoặc bàn mới:
     * - Kiểm tra đơn chưa CHECKED_IN, SERVING, hoặc quá giờ hẹn
     * - Kiểm tra trùng lịch trên Firestore (bàn đó đã có đơn CONFIRMED/WAITING chưa)
     * - Đổi bàn (giải phóng bàn cũ, giữ bàn mới) và cập nhật đơn
     */
    fun rescheduleBooking(
        bookingId: String,
        newDate: String,
        newTime: String,
        newTableId: String?,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (bookingId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_ID_REQUIRED)))
            return
        }
        if (!isValidSlotCriteria(newDate, newTime)) {
            onResult(Result.failure(IllegalArgumentException(ERROR_INVALID_SCHEDULE)))
            return
        }

        if (isPastSchedule(newDate, newTime)) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_PAST_SCHEDULE)))
            return
        }

        val bookingRef = collection.document(bookingId)

        firestore.runTransaction { tx ->
            val snapshot = tx.get(bookingRef)
            if (!snapshot.exists()) {
                throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
            }

            val booking = snapshot.toObject(Booking::class.java)
                ?: throw IllegalStateException(ERROR_BOOKING_INVALID)

            val currentStatus = BookingStatus.from(booking.status)
            if (currentStatus == BookingStatus.CHECKED_IN || currentStatus == BookingStatus.SERVING) {
                throw IllegalStateException(ERROR_BOOKING_CANNOT_MODIFY)
            }
            if (currentStatus == BookingStatus.CANCELLED ||
                currentStatus == BookingStatus.REJECTED ||
                currentStatus == BookingStatus.EXPIRED ||
                currentStatus == BookingStatus.NO_SHOW ||
                currentStatus == BookingStatus.COMPLETED
            ) {
                throw IllegalStateException(ERROR_BOOKING_ALREADY_FINISHED)
            }

            if (isPastSchedule(booking.date, booking.time)) {
                throw IllegalStateException(ERROR_BOOKING_PAST_SCHEDULE)
            }

            val targetTableId = if (!newTableId.isNullOrBlank()) newTableId else booking.tableId

            val oldSlotId = getSlotDocId(booking.tableId, booking.date, booking.time)
            val oldSlotRef = firestore.collection("tableSlots").document(oldSlotId)

            val newSlotId = getSlotDocId(targetTableId, newDate, newTime)
            val newSlotRef = firestore.collection("tableSlots").document(newSlotId)

            if (newSlotId != oldSlotId) {
                val newSlotSnap = tx.get(newSlotRef)
                if (newSlotSnap.exists() && newSlotSnap.getString("status") == "booked") {
                    throw IllegalStateException(ERROR_SLOT_CONFLICT)
                }

                tx.delete(oldSlotRef)
                val now = System.currentTimeMillis()
                val newSlotData = mapOf(
                    "id" to newSlotId,
                    "bookingId" to bookingId,
                    "restaurantId" to booking.restaurantId,
                    "tableId" to targetTableId,
                    "date" to newDate,
                    "time" to newTime,
                    "status" to "booked",
                    "createdAt" to now
                )
                tx.set(newSlotRef, newSlotData)
            }

            val updates = mutableMapOf<String, Any>(
                "date" to newDate,
                "time" to newTime,
                "tableId" to targetTableId
            )
            tx.update(bookingRef, updates)
            booking
        }.addOnSuccessListener { updatedBooking ->
            Log.i(TAG, "Đã đổi lịch thành công cho đơn #$bookingId")
            ReminderScheduler.cancelReminder(bookingId)
            val st = BookingStatus.from(updatedBooking.status)
            if (st == BookingStatus.CONFIRMED) {
                val newBooking = updatedBooking.copy(
                    id = bookingId,
                    date = newDate,
                    time = newTime,
                    tableId = if (!newTableId.isNullOrBlank()) newTableId else updatedBooking.tableId
                )
                ReminderScheduler.scheduleReminder(newBooking)
            }
            onResult(Result.success(Unit))
        }.addOnFailureListener { err ->
            Log.e(TAG, "Lỗi transaction reschedule: ${err.message}", err)
            when (err.message) {
                ERROR_SLOT_CONFLICT -> onResult(Result.failure(IllegalStateException(ERROR_SLOT_CONFLICT)))
                ERROR_BOOKING_CANNOT_MODIFY -> onResult(Result.failure(IllegalStateException(ERROR_BOOKING_CANNOT_MODIFY)))
                ERROR_BOOKING_ALREADY_FINISHED -> onResult(Result.failure(IllegalStateException(ERROR_BOOKING_ALREADY_FINISHED)))
                ERROR_BOOKING_PAST_SCHEDULE -> onResult(Result.failure(IllegalStateException(ERROR_BOOKING_PAST_SCHEDULE)))
                else -> onResult(Result.failure(normalizeBookingError(err)))
            }
        }
    }

    /**
     * Lấy danh sách lịch sử đặt bàn của khách hàng theo userId
     */
    fun getUserBookings(
        userId: String,
        onResult: (Result<List<Booking>>) -> Unit
    ) {
        if (userId.isBlank()) {
            onResult(Result.success(emptyList()))
            return
        }

        cleanupExpiredPaidBookings(userId)
        cleanupNoShowBookings(userId = userId)

        collection.whereEqualTo("userId", userId).get()
            .addOnSuccessListener { snapshot ->
                val bookings = snapshot.toObjects(Booking::class.java)
                onResult(Result.success(bookings))
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi getUserBookings: ${error.message}", error)
                onResult(Result.failure(error))
            }
    }

    fun cleanupNoShowBookings(restaurantId: String = "", userId: String = "") {
        val now = System.currentTimeMillis()

        val query = if (restaurantId.isNotBlank()) {
            collection.whereEqualTo("restaurantId", restaurantId)
                .whereEqualTo("status", BookingStatus.CONFIRMED.name)
        } else if (userId.isNotBlank()) {
            collection.whereEqualTo("userId", userId)
                .whereEqualTo("status", BookingStatus.CONFIRMED.name)
        } else {
            collection.whereEqualTo("status", BookingStatus.CONFIRMED.name)
        }

        query.get()
            .addOnSuccessListener { snapshot ->
                for (doc in snapshot.documents) {
                    val booking = doc.toObject(Booking::class.java)?.copy(id = doc.id) ?: continue
                    val apptTime = parseAppointmentTime(booking.date, booking.time) ?: continue
                    if (apptTime + NO_SHOW_GRACE_MS < now) {
                        updateBookingStatus(booking.id, BookingStatus.NO_SHOW) { result ->
                            result.onSuccess {
                                Log.i(TAG, "Đã tự động chuyển đơn CONFIRMED quá giờ 15 phút sang NO_SHOW: #${booking.id}")
                                NotificationRepository().createEventNotification(
                                    booking.copy(status = BookingStatus.NO_SHOW.name),
                                    BookingStatus.NO_SHOW
                                )
                                // TODO(T32): Báo danh sách chờ khi có bàn trống (nhả bàn)
                            }.onFailure { error ->
                                Log.e(TAG, "Không thể dọn đơn NO_SHOW #${booking.id}: ${error.message}", error)
                            }
                        }
                    }
                }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi cleanupNoShowBookings: ${error.message}", error)
            }
    }

    private fun parseAppointmentTime(dateStr: String, timeStr: String): Long? =
        parseBookingDateTimeMillis(dateStr, timeStr)

    private fun cleanupExpiredPaidBookings(userId: String) {
        if (userId.isBlank()) return
        val now = System.currentTimeMillis()
        val expiredThreshold = now - REVIEW_WINDOW_MS

        collection
            .whereEqualTo("userId", userId)
            .whereEqualTo("status", BookingStatus.PAID.name)
            .get()
            .addOnSuccessListener { snapshot ->
                for (doc in snapshot.documents) {
                    val booking = doc.toObject(Booking::class.java)?.copy(id = doc.id) ?: continue
                    val baseTime = if (booking.checkedInAt > 0) booking.checkedInAt else booking.createdAt
                    if (baseTime in 1..expiredThreshold) {
                        updateBookingStatus(booking.id, BookingStatus.COMPLETED) { result ->
                            result.onSuccess {
                                Log.i(TAG, "Đã tự động chuyển đơn PAID quá hạn đánh giá sang COMPLETED: #${booking.id}")
                            }
                        }
                    }
                }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "Lỗi cleanupExpiredPaidBookings: ${error.message}", error)
            }
    }

    /**
     * Kiểm tra thời gian lịch hẹn đã trôi qua so với hiện tại hay chưa
     */
    fun isPastSchedule(dateStr: String, timeStr: String): Boolean =
        isBookingPastTime(dateStr, timeStr)
}
