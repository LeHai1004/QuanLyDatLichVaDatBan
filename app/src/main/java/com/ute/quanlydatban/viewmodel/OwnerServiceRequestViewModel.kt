package com.ute.quanlydatban.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.ServiceRequest
import com.ute.quanlydatban.data.model.ServiceRequestStatus
import com.ute.quanlydatban.data.repository.OwnerServiceRequestRecord
import com.ute.quanlydatban.data.repository.ServiceRequestRepository

data class OwnerServiceRequestDisplay(
    val request: ServiceRequest,
    val bookingId: String = request.bookingId,
    val customerName: String = "",
    val tableName: String = "",
    val waitingMinutes: Long = 0,
    val tableId: String = request.tableId,
    val floor: Long? = null,
    val bookingTimeText: String = ""
)

class OwnerServiceRequestViewModel(
    private val repo: ServiceRequestRepository = ServiceRequestRepository()
) : ViewModel() {

    private val _requests = MutableLiveData<List<OwnerServiceRequestDisplay>>(emptyList())
    val requests: LiveData<List<OwnerServiceRequestDisplay>> = _requests

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private var listenerRegistration: ListenerRegistration? = null
    private var listeningRestaurantId: String = ""

    fun startListening(restaurantId: String) {
        if (restaurantId.isBlank() || (listeningRestaurantId == restaurantId && listenerRegistration != null && _errorMessage.value == null)) {
            return
        }
        stopListening()
        listeningRestaurantId = restaurantId
        _isLoading.value = true
        _errorMessage.value = null

        listenerRegistration = repo.listenActiveBookingRequests(restaurantId) { result ->
            result.onSuccess { records ->
                val now = System.currentTimeMillis()
                val sorted = records.map { it.toDisplay(now) }
                    .sortedWith(
                        compareBy<OwnerServiceRequestDisplay> { it.request.status == ServiceRequestStatus.HANDLED }
                            .thenByDescending { it.request.createdAt.takeIf { t -> t > 0L } ?: Long.MIN_VALUE }
                    )
                _errorMessage.value = null
                _isLoading.value = false
                _requests.value = sorted
            }.onFailure { err ->
                Log.e(TAG, "listenActiveBookingRequests failed: ${err.message}", err)
                _isLoading.value = false
                _errorMessage.value = ERROR_LOAD
            }
        }
    }

    private fun OwnerServiceRequestRecord.toDisplay(now: Long): OwnerServiceRequestDisplay {
        val diffMs = (now - request.createdAt).coerceAtLeast(0L)
        return OwnerServiceRequestDisplay(
            request = request,
            bookingId = bookingId,
            customerName = customerName,
            tableName = tableName,
            waitingMinutes = diffMs / (60 * 1000L),
            tableId = tableId,
            floor = floor,
            bookingTimeText = bookingTimeText
        )
    }

    fun markHandled(requestId: String, onResult: (Boolean, String?) -> Unit) {
        repo.markHandled(requestId) { result ->
            result.onSuccess {
                onResult(true, null)
            }.onFailure { err ->
                Log.e(TAG, "markHandled failed: ${err.message}", err)
                onResult(false, ERROR_HANDLE)
            }
        }
    }

    fun stopListening() {
        listenerRegistration?.remove()
        listenerRegistration = null
        listeningRestaurantId = ""
    }

    fun clearError() {
        _errorMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopListening()
    }

    class Factory(
        private val repository: ServiceRequestRepository = ServiceRequestRepository()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OwnerServiceRequestViewModel(repository) as T
        }
    }

    companion object {
        private const val TAG = "OwnerServiceReqVM"
        const val ERROR_LOAD = "SERVICE_LOAD_FAILED"
        const val ERROR_HANDLE = "SERVICE_HANDLE_FAILED"
    }
}
