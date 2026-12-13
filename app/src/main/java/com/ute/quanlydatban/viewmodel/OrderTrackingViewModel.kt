package com.ute.quanlydatban.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.OrderItem
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.repository.OrderRepository

data class OrderTrackingItem(
    val orderItem: OrderItem,
    val createdAt: Long = 0L
)

data class OrderTrackingTableInfo(
    val tableName: String = "",
    val floor: Long = 1L
)

class OrderTrackingViewModel(
    private val orderRepository: OrderRepository = OrderRepository(),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) : ViewModel() {

    private val _orderItems = MutableLiveData<List<OrderTrackingItem>>(emptyList())
    val orderItems: LiveData<List<OrderTrackingItem>> = _orderItems

    private val _tableInfo = MutableLiveData<OrderTrackingTableInfo?>(null)
    val tableInfo: LiveData<OrderTrackingTableInfo?> = _tableInfo

    private val _isPaid = MutableLiveData<Boolean>(false)
    val isPaid: LiveData<Boolean> = _isPaid

    private val _isServiceCompleted = MutableLiveData<Boolean>(false)
    val isServiceCompleted: LiveData<Boolean> = _isServiceCompleted

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private var itemsListener: ListenerRegistration? = null
    private var bookingListener: ListenerRegistration? = null
    private var loadedTableKey: String = ""

    fun startListening(bookingId: String) {
        if (bookingId.isBlank()) return
        _isLoading.value = true
        _errorMessage.value = null

        stopListening()
        itemsListener = orderRepository.listenOrderItemsWithTimeForBooking(bookingId) { result ->
            result.onSuccess { pairs ->
                val items = pairs.map { OrderTrackingItem(it.first, it.second) }
                val allServed = items.isNotEmpty() && items.all {
                    OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.SERVED
                }
                _errorMessage.value = null
                _isLoading.value = false
                _isServiceCompleted.value = allServed
                _orderItems.value = items
            }.onFailure { err ->
                Log.e(TAG, "Lỗi lắng nghe orderItems: ${err.message}", err)
                _isLoading.value = false
                _errorMessage.value = ERROR_LOAD
            }
        }

        bookingListener = firestore.collection("bookings").document(bookingId)
            .addSnapshotListener { doc, error ->
                if (error != null) {
                    Log.e(TAG, "Lỗi lắng nghe booking: ${error.message}", error)
                    return@addSnapshotListener
                }
                val booking = runCatching {
                    doc?.toObject(Booking::class.java)?.copy(id = doc.id)
                }.getOrNull() ?: return@addSnapshotListener

                val status = BookingStatus.from(booking.status)
                _isPaid.value = status == BookingStatus.PAID || status == BookingStatus.COMPLETED

                if (booking.restaurantId.isNotBlank() && booking.tableId.isNotBlank()) {
                    val key = "${booking.restaurantId}_${booking.tableId}"
                    if (loadedTableKey != key) {
                        loadedTableKey = key
                        firestore.collection("restaurants").document(booking.restaurantId)
                            .collection("tables").document(booking.tableId).get()
                            .addOnSuccessListener { tDoc ->
                                val table = tDoc.toObject(DiningTable::class.java)
                                val name = table?.name?.takeIf { it.isNotBlank() } ?: booking.tableId
                                val floor = table?.floor?.takeIf { it > 0L } ?: 1L
                                _tableInfo.value = OrderTrackingTableInfo(name, floor)
                            }
                    }
                }
            }
    }

    fun stopListening() {
        itemsListener?.remove()
        itemsListener = null
        bookingListener?.remove()
        bookingListener = null
    }

    fun clearError() {
        _errorMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopListening()
    }

    class Factory(
        private val repo: OrderRepository = OrderRepository()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OrderTrackingViewModel(repo) as T
        }
    }

    companion object {
        private const val TAG = "OrderTrackingVM"
        const val ERROR_LOAD = "ORDER_TRACKING_LOAD_FAILED"
    }
}
