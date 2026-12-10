package com.ute.quanlydatban.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.ServiceRequest
import com.ute.quanlydatban.data.model.ServiceRequestStatus
import com.ute.quanlydatban.data.model.ServiceRequestType
import com.ute.quanlydatban.data.model.User
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class OwnerServiceRequestRecord(
    val request: ServiceRequest,
    val bookingId: String,
    val customerName: String,
    val tableId: String,
    val tableName: String,
    val floor: Long?,
    val bookingTimeText: String
)

class ServiceRequestRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) : BaseRepository<ServiceRequest>(firestore.collection("serviceRequests"), ServiceRequest::class.java) {

    companion object {
        private const val TAG = "ServiceRequestRepo"
        private const val FIRESTORE_WHERE_IN_LIMIT = 10
        private const val TABLE_NAME_FIELD = "name"
        private const val FLOOR_FIELD = "floor"
    }

    /**
     * Gửi yêu cầu phục vụ từ khách hàng
     * Document ID cố định dạng: "{bookingId}_{type}" để tự động chống trùng yêu cầu
     */
    fun sendServiceRequest(
        booking: Booking,
        type: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (type !in setOf(ServiceRequestType.SERVICE, ServiceRequestType.WATER, ServiceRequestType.BILL)) {
            onResult(Result.failure(IllegalArgumentException("Loại yêu cầu không hợp lệ: $type")))
            return
        }
        if (booking.id.isBlank() || booking.restaurantId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Thiếu thông tin đặt bàn")))
            return
        }

        val status = BookingStatus.from(booking.status)
        if (status == BookingStatus.PAID || status == BookingStatus.COMPLETED) {
            onResult(Result.failure(IllegalStateException("BOOKING_PAID")))
            return
        }

        val requestId = "${booking.id}_${type}"
        val reqRef = collection.document(requestId)

        val billReqRef = collection.document("${booking.id}_${ServiceRequestType.BILL}")

        firestore.runTransaction { tx ->
            // BILL uses its own request document as the bill lock, so read that document only once.
            val requestSnap = tx.get(reqRef)
            if (type == ServiceRequestType.BILL) {
                if (isRequestBlocking(requestSnap)) {
                    throw IllegalStateException("BILL_REQUESTED")
                }
            } else {
                val billSnap = tx.get(billReqRef)
                if (isRequestBlocking(billSnap)) {
                    throw IllegalStateException("BILL_REQUESTED")
                }
                if (requestSnap.exists()) {
                    val currentStatus = requestSnap.get("status") as? String
                    if (currentStatus == null || currentStatus == ServiceRequestStatus.PENDING) {
                        throw IllegalStateException("PENDING_EXISTS")
                    }
                }
            }

            val newReq = ServiceRequest(
                id = requestId,
                bookingId = booking.id,
                tableId = booking.tableId,
                restaurantId = booking.restaurantId,
                type = type,
                status = ServiceRequestStatus.PENDING,
                createdAt = System.currentTimeMillis()
            )

            tx.set(reqRef, newReq)
            null
        }.addOnSuccessListener {
            onResult(Result.success(Unit))
        }.addOnFailureListener { err ->
            Log.e(
                "ServiceRequest",
                "sendServiceRequest failed: type=$type bookingId=${booking.id} " +
                    "restaurantId=${booking.restaurantId} tableId=${booking.tableId} " +
                    "exceptionType=${err.javaClass.name} message=${err.message}",
                err
            )
            onResult(Result.failure(err))
        }
    }

    private fun isRequestBlocking(snapshot: com.google.firebase.firestore.DocumentSnapshot): Boolean {
        if (!snapshot.exists()) return false
        val status = snapshot.get("status") as? String ?: return true
        return status == ServiceRequestStatus.PENDING || status == ServiceRequestStatus.HANDLED
    }

    /**
     * Lắng nghe danh sách các yêu cầu của booking này (khách hàng)
     */
    fun listenCustomerRequests(
        bookingId: String,
        onChange: (Result<List<ServiceRequest>>) -> Unit
    ): ListenerRegistration {
        if (bookingId.isBlank()) {
            onChange(Result.success(emptyList()))
            return collection.whereEqualTo("bookingId", "__NONE__").addSnapshotListener { _, _ -> }
        }

        return collection.whereEqualTo("bookingId", bookingId)
            .addSnapshotListener { snap, error ->
                when {
                    error != null -> onChange(Result.failure(error))
                    snap != null -> {
                        val list = snap.documents.mapNotNull { doc ->
                            try {
                                val obj = doc.toObject(ServiceRequest::class.java)
                                obj?.copy(id = doc.id)
                            } catch (_: Exception) {
                                null
                            }
                        }.sortedByDescending { it.createdAt }
                        onChange(Result.success(list))
                    }
                }
            }
    }

    /**
     * Lắng nghe yêu cầu phục vụ của các lượt đặt đang phục vụ (chủ quán)
     */
    fun listenActiveBookingRequests(
        restaurantId: String,
        onChange: (Result<List<OwnerServiceRequestRecord>>) -> Unit
    ): ListenerRegistration {
        if (restaurantId.isBlank()) {
            onChange(Result.success(emptyList()))
            return ListenerRegistration { }
        }

        var isRemoved = false
        var bookingsListener: ListenerRegistration? = null
        val requestListeners = mutableListOf<ListenerRegistration>()
        val activeBookings = mutableMapOf<String, Pair<Booking, String>>()
        val chunkedRequests = mutableMapOf<Int, List<ServiceRequest>>()
        val tableCache = mutableMapOf<String, Pair<String, Long?>>()
        val userCache = mutableMapOf<String, String>()
        var tablesLoaded = false
        var currentChunks: List<List<String>> = emptyList()

        fun emitRecords() {
            if (isRemoved || !tablesLoaded) return
            if (activeBookings.isEmpty()) {
                onChange(Result.success(emptyList()))
                return
            }
            if (chunkedRequests.size < currentChunks.size) return

            val records = chunkedRequests.values.flatten().mapNotNull { req ->
                val (booking, timeText) = activeBookings[req.bookingId] ?: return@mapNotNull null
                val tableId = booking.tableId.ifBlank { req.tableId }
                val (tableName, floor) = tableCache[tableId] ?: (tableId to null)
                val customerName = when {
                    booking.userId.isBlank() -> ""
                    else -> userCache[booking.userId].orEmpty()
                }
                OwnerServiceRequestRecord(
                    request = req,
                    bookingId = booking.id,
                    customerName = customerName,
                    tableId = tableId,
                    tableName = tableName,
                    floor = floor,
                    bookingTimeText = timeText
                )
            }.sortedByDescending { it.request.createdAt.takeIf { t -> t > 0L } ?: Long.MIN_VALUE }
            onChange(Result.success(records))
        }

        fun fetchMissingUsers(userIds: Set<String>) {
            val missing = userIds.filter { it.isNotBlank() && !userCache.containsKey(it) }
            missing.forEach { uid ->
                userCache[uid] = ""
                firestore.collection("users").document(uid).get()
                    .addOnSuccessListener { doc ->
                        val name = doc.toObject(User::class.java)?.name.orEmpty()
                        userCache[uid] = name
                        emitRecords()
                    }
            }
        }

        fun syncRequestListeners() {
            val newChunks = activeBookings.keys.sorted().chunked(FIRESTORE_WHERE_IN_LIMIT)
            if (newChunks == currentChunks) {
                emitRecords()
                return
            }
            requestListeners.forEach { it.remove() }
            requestListeners.clear()
            chunkedRequests.clear()
            currentChunks = newChunks

            if (newChunks.isEmpty()) {
                emitRecords()
                return
            }

            newChunks.forEachIndexed { index, chunk ->
                val reg = collection.whereIn("bookingId", chunk)
                    .addSnapshotListener { snap, error ->
                        if (isRemoved) return@addSnapshotListener
                        when {
                            error != null -> onChange(Result.failure(error))
                            snap != null -> {
                                chunkedRequests[index] = snap.documents.mapNotNull { doc ->
                                    try {
                                        doc.toObject(ServiceRequest::class.java)?.copy(id = doc.id)
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                                emitRecords()
                            }
                        }
                    }
                requestListeners.add(reg)
            }
        }

        firestore.collection("restaurants").document(restaurantId)
            .collection("tables").get()
            .addOnSuccessListener { tSnap ->
                if (isRemoved) return@addOnSuccessListener
                tSnap.documents.forEach { doc ->
                    tableCache[doc.id] = Pair(
                        doc.getString(TABLE_NAME_FIELD)?.takeIf(String::isNotBlank) ?: doc.id,
                        doc.getLong(FLOOR_FIELD)
                    )
                }
                tablesLoaded = true
                emitRecords()
            }
            .addOnFailureListener { error ->
                if (!isRemoved) {
                    Log.e(TAG, "Unable to load tables for service requests", error)
                    onChange(Result.failure(error))
                }
            }

        bookingsListener = firestore.collection("bookings")
            .whereEqualTo("restaurantId", restaurantId)
            .addSnapshotListener { bookingsSnap, error ->
                if (isRemoved) return@addSnapshotListener
                when {
                    error != null -> onChange(Result.failure(error))
                    bookingsSnap != null -> {
                        activeBookings.clear()
                        val userIds = mutableSetOf<String>()
                        val timeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
                        bookingsSnap.documents.forEach { doc ->
                            val booking = runCatching {
                                doc.toObject(Booking::class.java)?.copy(id = doc.id)
                            }.getOrNull() ?: return@forEach
                            val status = BookingStatus.from(booking.status)
                            if (status == BookingStatus.CHECKED_IN || status == BookingStatus.SERVING) {
                                val timeText = when {
                                    booking.checkedInAt > 0L -> timeFormatter.format(Date(booking.checkedInAt))
                                    booking.time.isNotBlank() -> booking.time
                                    else -> ""
                                }
                                activeBookings[booking.id] = booking to timeText
                                if (booking.userId.isNotBlank()) userIds.add(booking.userId)
                            }
                        }
                        fetchMissingUsers(userIds)
                        syncRequestListeners()
                    }
                }
            }

        return ListenerRegistration {
            isRemoved = true
            bookingsListener?.remove()
            bookingsListener = null
            requestListeners.forEach { it.remove() }
            requestListeners.clear()
            chunkedRequests.clear()
        }
    }

    /**
     * Đánh dấu yêu cầu đã xử lý
     */
    fun markHandled(
        requestId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (requestId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("requestId rỗng")))
            return
        }

        collection.document(requestId).update(
            mapOf(
                "status" to ServiceRequestStatus.HANDLED,
                "handledAt" to System.currentTimeMillis()
            )
        ).addOnSuccessListener {
            onResult(Result.success(Unit))
        }.addOnFailureListener { err ->
            Log.e(TAG, "Lỗi markHandled: ${err.message}", err)
            onResult(Result.failure(err))
        }
    }
}
