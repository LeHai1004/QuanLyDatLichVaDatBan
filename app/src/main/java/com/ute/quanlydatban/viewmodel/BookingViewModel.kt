package com.ute.quanlydatban.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.util.parseBookingDateTimeMillis
import java.util.Locale

class BookingViewModel(
    private val bookingRepository: BookingRepository = BookingRepository()
) : ViewModel() {

    companion object {
        const val ERROR_NO_DATE = "BOOKING_NO_DATE"
        const val ERROR_NO_TIME = "BOOKING_NO_TIME"
        const val ERROR_SELECTED_TIME_PASSED = "BOOKING_SELECTED_TIME_PASSED"
        const val ERROR_MIN_LEAD_TIME = "BOOKING_MIN_LEAD_TIME"
        const val ERROR_OUTSIDE_HOURS = "BOOKING_OUTSIDE_HOURS"
        private const val MIN_LEAD_TIME_MINUTES = 30
    }

    private val _restaurant = MutableLiveData<Restaurant?>()
    val restaurant: LiveData<Restaurant?> = _restaurant

    private val _selectedDate = MutableLiveData<String>()
    val selectedDate: LiveData<String> = _selectedDate

    private val _selectedTime = MutableLiveData<String>()
    val selectedTime: LiveData<String> = _selectedTime

    private val _selectedGuests = MutableLiveData<Long>(4L)
    val selectedGuests: LiveData<Long> = _selectedGuests

    private val _note = MutableLiveData<String>("")
    val note: LiveData<String> = _note

    private val _tables = MutableLiveData<List<DiningTable>>(emptyList())
    val tables: LiveData<List<DiningTable>> = _tables

    private val _selectedFloor = MutableLiveData<Long>(1L)
    val selectedFloor: LiveData<Long> = _selectedFloor

    private val _selectedTable = MutableLiveData<DiningTable?>()
    val selectedTable: LiveData<DiningTable?> = _selectedTable

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private val _bookingSuccess = MutableLiveData<Booking?>()
    val bookingSuccess: LiveData<Booking?> = _bookingSuccess

    private val _conflictMessage = MutableLiveData<String?>()
    val conflictMessage: LiveData<String?> = _conflictMessage

    private var bookingSubmissionInProgress = false

    fun initRestaurant(
        restaurantId: String,
        name: String? = null,
        address: String? = null,
        openTime: String? = null,
        closeTime: String? = null,
        deposit: Long? = null
    ) {
        if (restaurantId.isBlank()) return

        // Nếu đã có sẵn dữ liệu từ Intent thì khởi tạo trước
        if (!name.isNullOrBlank()) {
            _restaurant.value = Restaurant(
                id = restaurantId,
                name = name,
                address = address.orEmpty(),
                openTime = openTime ?: "09:00",
                closeTime = closeTime ?: "22:00",
                depositAmount = deposit ?: BookingRepository.DEFAULT_DEPOSIT_AMOUNT
            )
        }

        // Đồng thời tải đầy đủ từ Firestore
        _isLoading.value = true
        bookingRepository.getRestaurant(restaurantId) { result ->
            _isLoading.value = false
            result.onSuccess { res ->
                if (res != null) {
                    _restaurant.value = res
                    val currentTime = _selectedTime.value
                    if (!currentTime.isNullOrBlank() && validateTimeSelection(_selectedDate.value, currentTime, res) != null) {
                        _selectedTime.value = ""
                    }
                }
            }.onFailure { error ->
                Log.e("BookingViewModel", "Lỗi getRestaurant: ${error.message}", error)
            }
        }
    }

    fun setDate(dateStr: String) {
        _selectedDate.value = dateStr
        val currentTime = _selectedTime.value
        if (!currentTime.isNullOrBlank() && validateTimeSelection(dateStr, currentTime) != null) {
            _selectedTime.value = ""
        }
        val resId = _restaurant.value?.id.orEmpty()
        if (resId.isNotBlank() && tablesListener != null) {
            startListeningTables(resId)
        }
    }

    fun setTime(timeStr: String) {
        _selectedTime.value = timeStr
        val resId = _restaurant.value?.id.orEmpty()
        if (resId.isNotBlank() && tablesListener != null) {
            startListeningTables(resId)
        }
    }

    fun setGuests(guests: Long) {
        _selectedGuests.value = guests
        // Nếu đã chọn bàn mà số khách mới vượt capacity bàn thì bỏ chọn
        val currentTable = _selectedTable.value
        if (currentTable != null && currentTable.capacity < guests) {
            _selectedTable.value = null
        }
    }

    fun setNote(noteText: String) {
        _note.value = noteText
    }

    fun setFloor(floor: Long) {
        _selectedFloor.value = floor
    }

    // Chọn bàn và kiểm tra sức chứa + trạng thái
    fun selectTable(table: DiningTable): Boolean {
        if (table.status == "booked") {
            _errorMessage.value = "Bàn này đã có khách đặt. Vui lòng chọn bàn khác."
            return false
        }

        val guests = _selectedGuests.value ?: 1L
        if (table.capacity < guests) {
            _errorMessage.value = "Số người ($guests khách) vượt quá sức chứa của ${table.name} (${table.capacity} khách)."
            return false
        }

        _selectedTable.value = table
        return true
    }

    fun validateTimeSelection(
        dateStr: String?,
        timeStr: String?,
        res: Restaurant? = _restaurant.value
    ): String? {
        if (dateStr.isNullOrBlank()) return ERROR_NO_DATE
        if (timeStr.isNullOrBlank()) return ERROR_NO_TIME

        val selectedMinutes = parseTimeToMinutes(timeStr) ?: return ERROR_NO_TIME

        if (res != null && res.openTime.isNotBlank() && res.closeTime.isNotBlank()) {
            val openMinutes = parseTimeToMinutes(res.openTime)
            val closeMinutes = parseTimeToMinutes(res.closeTime)
            if (openMinutes != null && closeMinutes != null) {
                val isWithinHours = if (closeMinutes <= openMinutes) {
                    selectedMinutes >= openMinutes || selectedMinutes <= closeMinutes
                } else {
                    selectedMinutes in openMinutes..closeMinutes
                }
                if (!isWithinHours) {
                    return ERROR_OUTSIDE_HOURS
                }
            }
        }

        val scheduledMillis = parseBookingDateTimeMillis(dateStr, timeStr) ?: return ERROR_NO_TIME
        val minAllowedMillis = System.currentTimeMillis() + MIN_LEAD_TIME_MINUTES * 60_000L
        if (scheduledMillis < minAllowedMillis) {
            return ERROR_MIN_LEAD_TIME
        }

        return null
    }

    // Kiểm tra tính hợp lệ của Bước 1 (ngày, giờ, mở cửa)
    fun validateStep1(): Boolean {
        val error = validateTimeSelection(_selectedDate.value, _selectedTime.value)
        if (error != null) {
            _errorMessage.value = error
            return false
        }
        return true
    }

    private fun parseTimeToMinutes(timeStr: String): Int? {
        val parts = timeStr.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private var tablesListener: ListenerRegistration? = null

    fun startListeningTables(restaurantId: String) {
        if (restaurantId.isBlank()) return

        _isLoading.value = true
        _errorMessage.value = null

        val date = _selectedDate.value.orEmpty()
        val time = _selectedTime.value.orEmpty()

        tablesListener?.remove()
        tablesListener = bookingRepository.observeTables(
            restaurantId = restaurantId,
            date = date,
            time = time,
            onChange = { tableList ->
                _isLoading.value = false
                _tables.value = tableList
                val availableFloors = tableList.map { it.floor }.distinct().sorted()
                if (availableFloors.isNotEmpty() && !availableFloors.contains(_selectedFloor.value)) {
                    _selectedFloor.value = availableFloors.first()
                }
            },
            onError = { error ->
                _isLoading.value = false
                Log.e("BookingViewModel", "Lỗi observeTables: ${error.message}", error)
                _tables.value = emptyList()
                _selectedTable.value = null
                _errorMessage.value = BookingRepository.ERROR_TABLES_LOAD_FAILED
            }
        )
    }

    fun stopListeningTables() {
        tablesListener?.remove()
        tablesListener = null
    }

    fun clearSelectedTable() {
        _selectedTable.value = null
    }

    // Tải danh sách bàn của quán
    fun loadTables(restaurantId: String) {
        startListeningTables(restaurantId)
    }

    // Xác nhận đặt bàn (gọi Transaction Firestore)
    fun confirmBooking(onSuccess: (Booking) -> Unit) {
        if (bookingSubmissionInProgress) return

        val table = _selectedTable.value
        val res = _restaurant.value
        val date = _selectedDate.value.orEmpty()
        val time = _selectedTime.value.orEmpty()
        val guests = _selectedGuests.value ?: 2L
        val restaurantId = res?.id.orEmpty()

        if (table == null || restaurantId.isBlank()) {
            _errorMessage.value = "Vui lòng chọn bàn trước khi tiếp tục."
            return
        }

        val currentUserId = FirebaseAuth.getInstance().currentUser?.uid ?: "guest"
        val deposit = res?.depositAmount ?: BookingRepository.DEFAULT_DEPOSIT_AMOUNT

        val newBooking = Booking(
            userId = currentUserId,
            restaurantId = restaurantId,
            tableId = table.id,
            date = date,
            time = time,
            guests = guests,
            depositAmount = deposit,
            status = com.ute.quanlydatban.data.model.BookingStatus.PENDING.name,
            createdAt = System.currentTimeMillis()
        )

        _isLoading.value = true
        _errorMessage.value = null
        bookingSubmissionInProgress = true

        bookingRepository.findOwnPendingBookingForSlot(
            userId = currentUserId,
            restaurantId = restaurantId,
            date = date,
            time = time,
            tableId = table.id
        ) { pendingResult ->
            pendingResult.onSuccess { pendingBooking ->
                if (pendingBooking != null) {
                    bookingSubmissionInProgress = false
                    _isLoading.value = false
                    _bookingSuccess.value = pendingBooking
                    onSuccess(pendingBooking)
                } else {
                    bookingRepository.createBookingWithTransaction(newBooking) { result ->
                        bookingSubmissionInProgress = false
                        _isLoading.value = false
                        result.onSuccess { created ->
                            _bookingSuccess.value = created
                            onSuccess(created)
                        }.onFailure { error ->
                            Log.e("BookingViewModel", "Lỗi tạo booking: ${error.message}", error)
                            if (error.message == BookingRepository.ERROR_SLOT_CONFLICT) {
                                _conflictMessage.value = BookingRepository.ERROR_SLOT_CONFLICT
                                // Bỏ chọn bàn bị trùng và tải lại danh sách
                                _selectedTable.value = null
                                loadTables(restaurantId)
                            } else {
                                _errorMessage.value =
                                    error.message ?: BookingRepository.ERROR_BOOKING_OPERATION_FAILED
                            }
                        }
                    }
                }
            }.onFailure { error ->
                bookingSubmissionInProgress = false
                _isLoading.value = false
                Log.e("BookingViewModel", "Lỗi tìm booking đang giữ bàn: ${error.message}", error)
                _errorMessage.value = error.message ?: BookingRepository.ERROR_BOOKING_OPERATION_FAILED
            }
        }
    }

    fun clearMessages() {
        _errorMessage.value = null
        _conflictMessage.value = null
    }

    override fun onCleared() {
        super.onCleared()
        stopListeningTables()
    }

    class Factory(
        private val repository: BookingRepository = BookingRepository()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BookingViewModel(repository) as T
        }
    }
}
