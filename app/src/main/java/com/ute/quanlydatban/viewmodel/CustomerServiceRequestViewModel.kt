package com.ute.quanlydatban.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.ServiceRequestType
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.FirebaseFirestoreException
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.ServiceRequest
import com.ute.quanlydatban.data.repository.ServiceRequestRepository

data class CustomerServiceRequestResult(
    val type: String,
    val succeeded: Boolean,
    val messageRes: Int
)

class CustomerServiceRequestViewModel(
    private val repo: ServiceRequestRepository = ServiceRequestRepository()
) : ViewModel() {

    private val _requests = MutableLiveData<List<ServiceRequest>>(emptyList())
    val requests: LiveData<List<ServiceRequest>> = _requests

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _requestResult = MutableLiveData<CustomerServiceRequestResult?>()
    val requestResult: LiveData<CustomerServiceRequestResult?> = _requestResult

    private var listenerRegistration: ListenerRegistration? = null

    fun startListening(bookingId: String) {
        if (bookingId.isBlank()) return
        stopListening()
        listenerRegistration = repo.listenCustomerRequests(bookingId) { result ->
            result.onSuccess { list ->
                _requests.value = list
            }.onFailure { err ->
                Log.e("CustomerServiceReqVM", "Lỗi listenCustomerRequests: ${err.message}", err)
            }
        }
    }

    fun sendRequest(booking: Booking, type: String) {
        _isLoading.value = true
        _requestResult.value = null

        repo.sendServiceRequest(booking, type) { result ->
            _isLoading.value = false
            result.onSuccess {
                _requestResult.value = CustomerServiceRequestResult(
                    type = type,
                    succeeded = true,
                    messageRes = when (type) {
                        ServiceRequestType.BILL -> R.string.service_request_success_bill
                        ServiceRequestType.WATER -> R.string.service_request_success_water_short
                        else -> R.string.service_request_success_call_short
                    }
                )
            }.onFailure { err ->
                val firebaseCode = (err as? FirebaseFirestoreException)?.code
                Log.e(
                    "CustomerServiceReqVM",
                    "sendRequest failed: type=$type bookingId=${booking.id} restaurantId=${booking.restaurantId} " +
                        "tableId=${booking.tableId} status=${booking.status} firebaseCode=$firebaseCode " +
                        "exception=${err::class.java.name}: ${err.message}",
                    err
                )
                val messageRes = when {
                    err.message?.contains("BILL_REQUESTED") == true -> {
                        R.string.service_request_error_duplicate_short
                    }
                    err.message?.contains("PENDING_EXISTS") == true -> {
                        R.string.service_request_error_duplicate_short
                    }
                    err.message?.contains("BOOKING_PAID") == true -> {
                        R.string.service_request_error_paid
                    }
                    else -> {
                        R.string.service_request_error_generic
                    }
                }
                _requestResult.value = CustomerServiceRequestResult(type, false, messageRes)
            }
        }
    }

    fun stopListening() {
        listenerRegistration?.remove()
        listenerRegistration = null
    }

    fun clearRequestResult() {
        _requestResult.value = null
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
            return CustomerServiceRequestViewModel(repository) as T
        }
    }
}
