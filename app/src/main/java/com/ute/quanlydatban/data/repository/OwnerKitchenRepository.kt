package com.ute.quanlydatban.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.OrderItem
import com.ute.quanlydatban.data.model.User
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class KitchenOrderRecord(
    val orderItem: OrderItem,
    val bookingId: String,
    val customerName: String,
    val tableId: String,
    val tableName: String,
    val floor: Long?,
    val bookingTimeText: String,
    val createdAt: Long,
    val orderItemCreatedAt: Long? = null
)

class OwnerKitchenRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private data class ActiveBookingMeta(
        val booking: Booking,
        val bookingTimeText: String
    )

    fun listenRestaurantItems(
        restaurantId: String,
        onResult: (Result<List<KitchenOrderRecord>>) -> Unit
    ): ListenerRegistration {
        var isRemoved = false
        var bookingsListener: ListenerRegistration? = null
        val itemListeners = mutableListOf<ListenerRegistration>()
        val activeBookings = mutableMapOf<String, ActiveBookingMeta>()
        val chunkedItems = mutableMapOf<Int, List<Pair<OrderItem, Long?>>>()
        val tableCache = mutableMapOf<String, Pair<String, Long?>>()
        val userCache = mutableMapOf<String, String>()
        var tablesLoaded = false
        var currentChunks: List<List<String>> = emptyList()

        fun emitRecords() {
            if (isRemoved || !tablesLoaded) return
            if (activeBookings.isEmpty()) {
                onResult(Result.success(emptyList()))
                return
            }
            if (chunkedItems.size < currentChunks.size) return

            val records = chunkedItems.values.flatten().mapNotNull { (item, orderItemCreatedAt) ->
                val meta = activeBookings[item.bookingId] ?: return@mapNotNull null
                val booking = meta.booking
                val tableId = booking.tableId
                if (tableId.isBlank()) return@mapNotNull null
                val (tableName, floor) = tableCache[tableId] ?: (tableId to null)
                val customerName = when {
                    booking.userId.isBlank() -> ""
                    else -> userCache[booking.userId].orEmpty()
                }
                KitchenOrderRecord(
                    orderItem = item,
                    bookingId = booking.id,
                    customerName = customerName,
                    tableId = tableId,
                    tableName = tableName,
                    floor = floor,
                    bookingTimeText = meta.bookingTimeText,
                    createdAt = orderItemCreatedAt?.takeIf { it > 0L } ?: booking.createdAt,
                    orderItemCreatedAt = orderItemCreatedAt?.takeIf { it > 0L }
                )
            }.sortedByDescending { it.createdAt.takeIf { t -> t > 0L } ?: Long.MIN_VALUE }
            onResult(Result.success(records))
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

        fun syncItemListeners() {
            val newChunks = activeBookings.keys.sorted().chunked(FIRESTORE_WHERE_IN_LIMIT)
            if (newChunks == currentChunks) {
                emitRecords()
                return
            }
            itemListeners.forEach { it.remove() }
            itemListeners.clear()
            chunkedItems.clear()
            currentChunks = newChunks

            if (newChunks.isEmpty()) {
                emitRecords()
                return
            }

            newChunks.forEachIndexed { index, chunk ->
                val reg = firestore.collection("orderItems")
                    .whereIn("bookingId", chunk)
                    .addSnapshotListener { itemsSnapshot, error ->
                        if (isRemoved) return@addSnapshotListener
                        when {
                            error != null -> {
                                Log.e(TAG, "Unable to listen for kitchen items", error)
                                onResult(Result.failure(error))
                            }
                            itemsSnapshot != null -> {
                                chunkedItems[index] = itemsSnapshot.documents.mapNotNull { document ->
                                    runCatching {
                                        document.toObject(OrderItem::class.java)?.copy(id = document.id)?.let { item ->
                                            item to document.getLong(CREATED_AT_FIELD)
                                        }
                                    }.getOrNull()
                                }
                                emitRecords()
                            }
                        }
                    }
                itemListeners.add(reg)
            }
        }

        firestore.collection("restaurants").document(restaurantId)
            .collection("tables").get()
            .addOnSuccessListener { tablesSnapshot ->
                if (isRemoved) return@addOnSuccessListener
                tablesSnapshot.documents.forEach { document ->
                    tableCache[document.id] = Pair(
                        document.getString(TABLE_NAME_FIELD)?.takeIf(String::isNotBlank) ?: document.id,
                        document.getLong(FLOOR_FIELD)
                    )
                }
                tablesLoaded = true
                emitRecords()
            }
            .addOnFailureListener { error ->
                if (!isRemoved) {
                    Log.e(TAG, "Unable to load tables for kitchen", error)
                    onResult(Result.failure(error))
                }
            }

        bookingsListener = firestore.collection("bookings")
            .whereEqualTo("restaurantId", restaurantId)
            .addSnapshotListener { bookingsSnapshot, error ->
                if (isRemoved) return@addSnapshotListener
                when {
                    error != null -> {
                        Log.e(TAG, "Unable to listen for active bookings", error)
                        onResult(Result.failure(error))
                    }
                    bookingsSnapshot != null -> {
                        activeBookings.clear()
                        val userIds = mutableSetOf<String>()
                        val timeFormatter = SimpleDateFormat("HH:mm", Locale.getDefault())
                        bookingsSnapshot.documents.forEach { doc ->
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
                                activeBookings[booking.id] = ActiveBookingMeta(booking, timeText)
                                if (booking.userId.isNotBlank()) userIds.add(booking.userId)
                            }
                        }
                        fetchMissingUsers(userIds)
                        syncItemListeners()
                    }
                }
            }

        return ListenerRegistration {
            isRemoved = true
            bookingsListener?.remove()
            bookingsListener = null
            itemListeners.forEach { it.remove() }
            itemListeners.clear()
            chunkedItems.clear()
        }
    }

    companion object {
        private const val TAG = "OwnerKitchenRepository"
        private const val FIRESTORE_WHERE_IN_LIMIT = 10
        private const val CREATED_AT_FIELD = "createdAt"
        private const val TABLE_NAME_FIELD = "name"
        private const val FLOOR_FIELD = "floor"
    }
}
