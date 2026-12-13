package com.ute.quanlydatban.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.OrderItem
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.repository.KitchenOrderRecord
import com.ute.quanlydatban.data.repository.OwnerKitchenRepository
import com.ute.quanlydatban.data.repository.OwnerRepository
import com.ute.quanlydatban.data.repository.OrderRepository

data class KitchenItemDisplay(
    val orderItem: OrderItem,
    val bookingId: String = orderItem.bookingId,
    val customerName: String = "",
    val tableName: String = "",
    val sourceText: String = "",
    val tableId: String = "",
    val floor: Long? = null,
    val bookingTimeText: String = "",
    val createdAt: Long = 0L,
    val orderItemCreatedAt: Long? = null
)

class OwnerKitchenViewModel(
    private val kitchenRepository: OwnerKitchenRepository = OwnerKitchenRepository(),
    private val orderRepository: OrderRepository = OrderRepository(),
    private val ownerRepository: OwnerRepository = OwnerRepository()
) : ViewModel() {

    private val _kitchenItems = MutableLiveData<List<KitchenItemDisplay>>(emptyList())
    val kitchenItems: LiveData<List<KitchenItemDisplay>> = _kitchenItems

    private val _isLoading = MutableLiveData(true)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private var listenerRegistration: ListenerRegistration? = null
    private var listeningRestaurantId = ""
    private var loadedRestaurantId = ""
    private var returnToDoneTab = false

    fun startListening(restaurantId: String) {
        if (restaurantId.isBlank() || listeningRestaurantId == restaurantId && listenerRegistration != null && _errorMessage.value == null) return
        stopListening()
        listeningRestaurantId = restaurantId
        _isLoading.value = true
        _errorMessage.value = null
        listenerRegistration = kitchenRepository.listenRestaurantItems(restaurantId) { result ->
            result.onSuccess { records ->
                loadedRestaurantId = restaurantId
                val sorted = records.map { it.toDisplayItem() }
                    .sortedWith(
                        compareBy<KitchenItemDisplay> { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.SERVED }
                            .thenByDescending { it.createdAt.takeIf { t -> t > 0L } ?: Long.MIN_VALUE }
                    )
                _errorMessage.value = null
                _isLoading.value = false
                _kitchenItems.value = sorted
            }.onFailure { error ->
                Log.e(TAG, "Kitchen snapshot failed", error)
                _isLoading.value = false
                _errorMessage.value = ERROR_LOAD
            }
        }
    }

    fun getOwnerRestaurant(onResult: (Result<com.ute.quanlydatban.data.model.Restaurant>) -> Unit) {
        ownerRepository.getOwnerRestaurant(onResult)
    }

    private fun KitchenOrderRecord.toDisplayItem() = KitchenItemDisplay(
        orderItem = orderItem,
        bookingId = bookingId,
        customerName = customerName,
        tableName = tableName,
        sourceText = orderItem.source,
        tableId = tableId,
        floor = floor,
        bookingTimeText = bookingTimeText,
        createdAt = createdAt,
        orderItemCreatedAt = orderItemCreatedAt
    )

    fun transitionStatus(item: KitchenItemDisplay, nextStatus: OrderItemStatus, onResult: (Boolean, String?) -> Unit) {
        val currentStatus = OrderItemStatus.from(item.orderItem.status)
        orderRepository.updateOrderItemStatusTransaction(
            orderItemId = item.orderItem.id,
            expectedCurrentStatus = currentStatus,
            nextStatus = nextStatus
        ) { result ->
            result.onSuccess { onResult(true, null) }
                .onFailure { error ->
                    val message = if (error.message?.contains("STATUS_CONFLICT") == true) ERROR_CONFLICT
                    else ERROR_UPDATE
                    onResult(false, message)
                }
        }
    }

    fun stopListening() {
        listenerRegistration?.remove()
        listenerRegistration = null
        listeningRestaurantId = ""
    }

    fun hasLoadedRestaurant(restaurantId: String): Boolean =
        loadedRestaurantId == restaurantId

    fun clearError() { _errorMessage.value = null }

    fun requestDoneTabOnReturn() { returnToDoneTab = true }

    fun consumeDoneTabRequest(): Boolean {
        val requested = returnToDoneTab
        returnToDoneTab = false
        return requested
    }

    override fun onCleared() {
        stopListening()
        super.onCleared()
    }

    class Factory(
        private val kitchenRepo: OwnerKitchenRepository = OwnerKitchenRepository(),
        private val orderRepo: OrderRepository = OrderRepository(),
        private val ownerRepo: OwnerRepository = OwnerRepository(),
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = OwnerKitchenViewModel(kitchenRepo, orderRepo, ownerRepo) as T
    }

    companion object {
        private const val TAG = "OwnerKitchenVM"
        const val TAB_ACTIVE = 0
        const val TAB_DONE = 1
        const val ERROR_LOAD = "KITCHEN_LOAD_FAILED"
        const val ERROR_CONFLICT = "KITCHEN_STATUS_CONFLICT"
        const val ERROR_UPDATE = "KITCHEN_UPDATE_FAILED"
    }
}
