package com.ute.quanlydatban.data.repository

import android.content.Context
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.model.ServiceRequestStatus

class OwnerDashboardBadgeRepository(
    context: Context,
    private val kitchenRepository: OwnerKitchenRepository = OwnerKitchenRepository(),
    private val serviceRequestRepository: ServiceRequestRepository = ServiceRequestRepository()
) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun listenKitchenBadge(
        restaurantId: String,
        onCount: (Result<Int>) -> Unit
    ): ListenerRegistration = kitchenRepository.listenRestaurantItems(restaurantId) { result ->
        result.onSuccess { records ->
            val seenAt = preferences.getLong(seenAtKey(KITCHEN_TYPE, restaurantId), 0L)
            val seenIds = preferences.getStringSet(seenIdsKey(restaurantId), emptySet()).orEmpty()
            val count = records.asSequence()
                .filter { record ->
                    record.orderItem.status == OrderItemStatus.WAITING.name ||
                        record.orderItem.status == OrderItemStatus.COOKING.name
                }
                .count { record ->
                    val createdAt = record.orderItemCreatedAt
                    if (createdAt != null) createdAt > seenAt
                    else record.orderItem.id !in seenIds
                }
            onCount(Result.success(count))
        }.onFailure { error ->
            onCount(Result.failure(error))
        }
    }

    fun listenServiceBadge(
        restaurantId: String,
        onCount: (Result<Int>) -> Unit
    ): ListenerRegistration = serviceRequestRepository.listenActiveBookingRequests(restaurantId) { result ->
        result.onSuccess { records ->
            val seenAt = preferences.getLong(seenAtKey(SERVICE_TYPE, restaurantId), 0L)
            val count = records.asSequence()
                .map { it.request }
                .filter { it.status != ServiceRequestStatus.HANDLED && it.createdAt > seenAt }
                .distinctBy { it.id }
                .count()
            onCount(Result.success(count))
        }.onFailure { error ->
            onCount(Result.failure(error))
        }
    }

    fun markKitchenViewed(restaurantId: String, missingCreatedAtItemIds: Set<String>) {
        if (restaurantId.isBlank()) return
        preferences.edit()
            .putLong(seenAtKey(KITCHEN_TYPE, restaurantId), System.currentTimeMillis())
            .putStringSet(seenIdsKey(restaurantId), missingCreatedAtItemIds.toSet())
            .apply()
    }

    fun markServiceViewed(restaurantId: String) {
        if (restaurantId.isBlank()) return
        preferences.edit()
            .putLong(seenAtKey(SERVICE_TYPE, restaurantId), System.currentTimeMillis())
            .apply()
    }

    private fun seenAtKey(type: String, restaurantId: String) = "${type}_seen_at_$restaurantId"

    private fun seenIdsKey(restaurantId: String) = "${KITCHEN_TYPE}_seen_ids_$restaurantId"

    companion object {
        private const val PREFERENCES_NAME = "owner_dashboard_badges"
        private const val KITCHEN_TYPE = "kitchen"
        private const val SERVICE_TYPE = "service"
    }
}
