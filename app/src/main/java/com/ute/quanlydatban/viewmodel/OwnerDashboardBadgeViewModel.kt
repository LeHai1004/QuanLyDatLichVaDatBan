package com.ute.quanlydatban.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.repository.OwnerDashboardBadgeRepository

class OwnerDashboardBadgeViewModel(
    private val repository: OwnerDashboardBadgeRepository
) : ViewModel() {

    private val _kitchenCount = MutableLiveData(0)
    val kitchenCount: LiveData<Int> = _kitchenCount

    private val _serviceCount = MutableLiveData(0)
    val serviceCount: LiveData<Int> = _serviceCount

    private var kitchenListener: ListenerRegistration? = null
    private var serviceListener: ListenerRegistration? = null
    private var listeningRestaurantId = ""

    fun startObserving(restaurantId: String) {
        if (restaurantId.isBlank()) return
        if (listeningRestaurantId == restaurantId &&
            kitchenListener != null &&
            serviceListener != null
        ) {
            return
        }

        stopObserving()
        listeningRestaurantId = restaurantId
        _kitchenCount.value = 0
        _serviceCount.value = 0
        try {
            kitchenListener = repository.listenKitchenBadge(restaurantId) { result ->
                result.onSuccess { count ->
                    _kitchenCount.postValue(count.coerceAtLeast(0))
                }.onFailure { error ->
                    Log.e(TAG, "Kitchen badge listener failed", error)
                    _kitchenCount.postValue(0)
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start kitchen badge listener", error)
            _kitchenCount.value = 0
        }
        try {
            serviceListener = repository.listenServiceBadge(restaurantId) { result ->
                result.onSuccess { count ->
                    _serviceCount.postValue(count.coerceAtLeast(0))
                }.onFailure { error ->
                    Log.e(TAG, "Service badge listener failed", error)
                    _serviceCount.postValue(0)
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start service badge listener", error)
            _serviceCount.value = 0
        }
    }

    fun markKitchenViewed(restaurantId: String, items: List<KitchenItemDisplay>) {
        if (restaurantId.isBlank()) return
        val missingCreatedAtItemIds = items.asSequence()
            .filter { item ->
                item.orderItem.status == OrderItemStatus.WAITING.name ||
                    item.orderItem.status == OrderItemStatus.COOKING.name
            }
            .filter { it.orderItemCreatedAt == null }
            .map { it.orderItem.id }
            .filter(String::isNotBlank)
            .toSet()
        repository.markKitchenViewed(restaurantId, missingCreatedAtItemIds)
        _kitchenCount.value = 0
    }

    fun markServiceViewed(restaurantId: String) {
        if (restaurantId.isBlank()) return
        repository.markServiceViewed(restaurantId)
        _serviceCount.value = 0
    }

    fun stopObserving() {
        kitchenListener?.remove()
        kitchenListener = null
        serviceListener?.remove()
        serviceListener = null
        listeningRestaurantId = ""
    }

    override fun onCleared() {
        stopObserving()
        super.onCleared()
    }

    class Factory(context: Context) : ViewModelProvider.Factory {
        private val applicationContext = context.applicationContext

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OwnerDashboardBadgeViewModel(
                OwnerDashboardBadgeRepository(applicationContext)
            ) as T
        }
    }

    companion object {
        private const val TAG = "OwnerDashboardBadgeVM"
    }
}
