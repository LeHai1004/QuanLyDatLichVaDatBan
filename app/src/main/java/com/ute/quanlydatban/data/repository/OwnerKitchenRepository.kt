package com.ute.quanlydatban.data.repository

import android.util.Log
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.OrderItem

data class KitchenOrderRecord(
    val orderItem: OrderItem,
    val tableId: String,
    val tableName: String,
    val floor: Long?,
    val createdAt: Long
)

class OwnerKitchenRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    fun listenRestaurantItems(
        restaurantId: String,
        onResult: (Result<List<KitchenOrderRecord>>) -> Unit
    ): ListenerRegistration {
        return firestore.collection("orderItems").addSnapshotListener { itemsSnapshot, error ->
            when {
                error != null -> {
                    Log.e(TAG, "Unable to listen for kitchen items", error)
                    onResult(Result.failure(error))
                }
                itemsSnapshot != null -> {
                    val items = itemsSnapshot.documents.mapNotNull { document ->
                        runCatching {
                            document.toObject(OrderItem::class.java)?.copy(id = document.id)?.let { item ->
                                item to (document.getLong(CREATED_AT_FIELD) ?: 0L)
                            }
                        }.getOrNull()
                    }
                    enrichItems(restaurantId, items, onResult)
                }
            }
        }
    }

    private fun enrichItems(
        restaurantId: String,
        items: List<Pair<OrderItem, Long>>,
        onResult: (Result<List<KitchenOrderRecord>>) -> Unit
    ) {
        firestore.collection("bookings")
            .whereEqualTo("restaurantId", restaurantId)
            .get()
            .addOnSuccessListener { bookingsSnapshot ->
                val bookings = bookingsSnapshot.documents.associate { document ->
                    document.id to Pair(
                        document.getString(TABLE_ID_FIELD).orEmpty(),
                        document.getLong(CREATED_AT_FIELD) ?: 0L
                    )
                }
                firestore.collection("restaurants").document(restaurantId)
                    .collection("tables").get()
                    .addOnSuccessListener { tablesSnapshot ->
                        val tables = tablesSnapshot.documents.associate { document ->
                            document.id to Pair(
                                document.getString(TABLE_NAME_FIELD)?.takeIf(String::isNotBlank) ?: document.id,
                                document.getLong(FLOOR_FIELD)
                            )
                        }
                        val records = items.mapNotNull { (item, createdAt) ->
                            val (tableId, bookingCreatedAt) = bookings[item.bookingId] ?: return@mapNotNull null
                            if (tableId.isBlank()) return@mapNotNull null
                            val (tableName, floor) = tables[tableId] ?: (tableId to null)
                            KitchenOrderRecord(
                                orderItem = item,
                                tableId = tableId,
                                tableName = tableName,
                                floor = floor,
                                createdAt = createdAt.takeIf { it > 0L } ?: bookingCreatedAt
                            )
                        }
                        onResult(Result.success(records))
                    }
                    .addOnFailureListener { onResult(Result.failure(it)) }
            }
            .addOnFailureListener { onResult(Result.failure(it)) }
    }

    companion object {
        private const val TAG = "OwnerKitchenRepository"
        private const val CREATED_AT_FIELD = "createdAt"
        private const val TABLE_ID_FIELD = "tableId"
        private const val TABLE_NAME_FIELD = "name"
        private const val FLOOR_FIELD = "floor"
    }
}
