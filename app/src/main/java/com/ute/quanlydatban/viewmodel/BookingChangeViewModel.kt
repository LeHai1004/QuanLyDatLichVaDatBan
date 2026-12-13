package com.ute.quanlydatban.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.data.repository.BookingRepository

class BookingChangeViewModel(
    private val bookingRepository: BookingRepository = BookingRepository()
) : ViewModel() {

    private val _booking = MutableLiveData<Booking?>()
    val booking: LiveData<Booking?> = _booking

    private val _currentTable = MutableLiveData<DiningTable?>()
    val currentTable: LiveData<DiningTable?> = _currentTable

    private val _restaurant = MutableLiveData<Restaurant?>()
    val restaurant: LiveData<Restaurant?> = _restaurant

    private val _tables = MutableLiveData<List<DiningTable>>(emptyList())
    val tables: LiveData<List<DiningTable>> = _tables

    private val _selectedDate = MutableLiveData<String>()
    val selectedDate: LiveData<String> = _selectedDate

    private val _selectedTime = MutableLiveData<String>()
    val selectedTime: LiveData<String> = _selectedTime

    private val _selectedTable = MutableLiveData<DiningTable?>()
    val selectedTable: LiveData<DiningTable?> = _selectedTable

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private val _changeSuccess = MutableLiveData<Boolean>(false)
    val changeSuccess: LiveData<Boolean> = _changeSuccess

    private val _cancelSuccess = MutableLiveData<Boolean>(false)
    val cancelSuccess: LiveData<Boolean> = _cancelSuccess

    fun loadBooking(bookingId: String) {
        if (bookingId.isBlank()) return
        _isLoading.value = true
        _errorMessage.value = null

        bookingRepository.get(bookingId) { result ->
            _isLoading.value = false
            result.onSuccess { b ->
                _booking.value = b
                if (b != null) {
                    _selectedDate.value = b.date
                    _selectedTime.value = b.time
                    bookingRepository.getTable(b.restaurantId, b.tableId) { tableResult ->
                        _currentTable.value = tableResult.getOrNull()
                    }
                    loadRestaurantAndTables(b.restaurantId, b.tableId)
                } else {
                    _errorMessage.value = BookingRepository.ERROR_BOOKING_NOT_FOUND
                }
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Không tìm thấy thông tin đơn đặt bàn"
            }
        }
    }

    private fun loadRestaurantAndTables(restaurantId: String, currentTableId: String) {
        if (restaurantId.isBlank()) return

        bookingRepository.getRestaurant(restaurantId) { resResult ->
            resResult.onSuccess { res ->
                _restaurant.value = res
            }
        }

        val date = _selectedDate.value.orEmpty()
        val time = _selectedTime.value.orEmpty()

        bookingRepository.getTables(restaurantId, date, time) { tableResult ->
            tableResult.onSuccess { list ->
                _tables.value = list
                // Tìm bàn hiện tại
                val cur = list.firstOrNull { it.id == currentTableId }
                _selectedTable.value = cur
            }.onFailure { error ->
                _tables.value = emptyList()
                _selectedTable.value = null
                _errorMessage.value = error.message ?: BookingRepository.ERROR_TABLES_LOAD_FAILED
            }
        }
    }

    fun setDate(date: String) {
        _selectedDate.value = date
        val resId = _restaurant.value?.id.orEmpty()
        val curTableId = _selectedTable.value?.id.orEmpty()
        if (resId.isNotBlank()) {
            loadRestaurantAndTables(resId, curTableId)
        }
    }

    fun setTime(time: String) {
        _selectedTime.value = time
        val resId = _restaurant.value?.id.orEmpty()
        val curTableId = _selectedTable.value?.id.orEmpty()
        if (resId.isNotBlank()) {
            loadRestaurantAndTables(resId, curTableId)
        }
    }

    fun selectTable(table: DiningTable) {
        _selectedTable.value = table
    }

    fun submitReschedule() {
        if (_isLoading.value == true) return
        val current = _booking.value
        if (current == null) {
            _errorMessage.value = BookingRepository.ERROR_BOOKING_NOT_FOUND
            return
        }
        if (!canModifyBooking(current)) {
            _errorMessage.value = BookingRepository.ERROR_BOOKING_CANNOT_MODIFY
            return
        }
        val newDate = _selectedDate.value.orEmpty()
        val newTime = _selectedTime.value.orEmpty()
        val table = _selectedTable.value

        if (newDate.isBlank() || newTime.isBlank()) {
            _errorMessage.value = "Vui lòng chọn ngày và giờ mới."
            return
        }

        if (newDate == current.date && newTime == current.time && table?.id == current.tableId) {
            _errorMessage.value = "Vui lòng chọn ngày, giờ hoặc bàn mới khác với lịch hẹn hiện tại."
            return
        }

        _isLoading.value = true
        _errorMessage.value = null

        bookingRepository.rescheduleBooking(
            bookingId = current.id,
            newDate = newDate,
            newTime = newTime,
            newTableId = table?.id
        ) { result ->
            _isLoading.value = false
            result.onSuccess {
                _changeSuccess.value = true
            }.onFailure { err ->
                _errorMessage.value = err.message ?: BookingRepository.ERROR_BOOKING_OPERATION_FAILED
            }
        }
    }

    fun submitCancel() {
        if (_isLoading.value == true) return
        val current = _booking.value
        if (current == null) {
            _errorMessage.value = BookingRepository.ERROR_BOOKING_NOT_FOUND
            return
        }
        if (!canModifyBooking(current)) {
            _errorMessage.value = BookingRepository.ERROR_BOOKING_CANCEL_NOT_ALLOWED
            return
        }
        _isLoading.value = true
        _errorMessage.value = null

        bookingRepository.cancelBookingByCustomer(current.id) { result ->
            _isLoading.value = false
            result.onSuccess {
                _cancelSuccess.value = true
            }.onFailure { err ->
                _errorMessage.value = err.message ?: BookingRepository.ERROR_BOOKING_OPERATION_FAILED
            }
        }
    }

    fun consumeChangeSuccess(): Boolean {
        if (_changeSuccess.value != true) return false
        _changeSuccess.value = false
        return true
    }

    fun consumeCancelSuccess(): Boolean {
        if (_cancelSuccess.value != true) return false
        _cancelSuccess.value = false
        return true
    }

    private fun canModifyBooking(booking: Booking): Boolean =
        BookingStatus.from(booking.status) in setOf(
            BookingStatus.PENDING,
            BookingStatus.WAITING,
            BookingStatus.CONFIRMED
        )
}
