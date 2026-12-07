package com.ute.quanlydatban.viewmodel

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.BookingGuest
import com.ute.quanlydatban.data.model.OrderItem
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.data.repository.SplitBillCalculator
import com.ute.quanlydatban.data.repository.SplitBillRepository
import com.ute.quanlydatban.data.repository.VoucherRepository
import com.ute.quanlydatban.ui.customer.split.SplitPersonUiModel

class SplitBillViewModel(
    private val repository: SplitBillRepository = SplitBillRepository(),
    private val bookingRepository: BookingRepository = BookingRepository(),
    private val voucherRepository: VoucherRepository = VoucherRepository()
) : ViewModel() {

    companion object {
        const val MODE_EQUAL = "EQUAL"
        const val MODE_ITEMS = "ITEMS"

        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return SplitBillViewModel() as T
            }
        }
    }

    private var currentBookingId: String = ""
    private var resolvedBooking: Booking? = null
    private var isFinalizing = false

    private val _mode = MutableLiveData<String>(MODE_EQUAL)
    val mode: LiveData<String> = _mode

    private val _totalPayable = MutableLiveData<Long>(0L)
    val totalPayable: LiveData<Long> = _totalPayable

    private val _orderItems = MutableLiveData<List<OrderItem>>(emptyList())
    val orderItems: LiveData<List<OrderItem>> = _orderItems

    private val _guestCount = MutableLiveData<Int>(2)
    val guestCount: LiveData<Int> = _guestCount

    private val _persons = MutableLiveData<List<SplitPersonUiModel>>(emptyList())
    val persons: LiveData<List<SplitPersonUiModel>> = _persons

    private val _remainderNotice = MutableLiveData<String?>()
    val remainderNotice: LiveData<String?> = _remainderNotice

    private val _itemAssignments = MutableLiveData<Map<String, Int>>(emptyMap())
    val itemAssignments: LiveData<Map<String, Int>> = _itemAssignments

    private val _itemAssignError = MutableLiveData<String?>()
    val itemAssignError: LiveData<String?> = _itemAssignError

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private val _allPaid = MutableLiveData<Boolean>(false)
    val allPaid: LiveData<Boolean> = _allPaid

    private var guestsListener: ListenerRegistration? = null

    fun startObserving(bookingId: String) {
        if (bookingId.isBlank()) return
        guestsListener?.remove()
        guestsListener = repository.observeGuests(
            bookingId = bookingId,
            onChange = { guests ->
                updateGuestsRealtime(guests)
            },
            onError = { err ->
                Log.e("SplitBillVM", "Lỗi observeGuests: ${err.message}", err)
            }
        )
    }

    fun stopObserving() {
        guestsListener?.remove()
        guestsListener = null
    }

    fun finalizeSplitBill(onResult: (Result<Unit>) -> Unit) {
        if (isFinalizing) return

        val currentPersons = _persons.value.orEmpty()
        if (currentPersons.isEmpty() || currentPersons.any { !it.isPaid }) {
            onResult(Result.failure(IllegalStateException("SPLIT_BILL_NOT_FULLY_PAID")))
            return
        }

        isFinalizing = true
        repository.loadBookingAndOrderItems(currentBookingId) { loadResult ->
            loadResult.onSuccess { (booking, _) ->
                resolvedBooking = booking
                when (BookingStatus.from(booking.status)) {
                    BookingStatus.PAID ->
                        finishFinalization(Result.success(Unit), onResult)
                    BookingStatus.SERVING -> {
                        bookingRepository.updateBookingStatus(
                            currentBookingId,
                            BookingStatus.PAID
                        ) { statusResult ->
                            statusResult.onSuccess {
                                finishFinalization(Result.success(Unit), onResult)
                            }.onFailure { error ->
                                finishFinalization(Result.failure(error), onResult)
                            }
                        }
                    }
                    else -> finishFinalization(
                        Result.failure(IllegalStateException("BOOKING_NOT_SERVING")),
                        onResult
                    )
                }
            }.onFailure { error ->
                finishFinalization(Result.failure(error), onResult)
            }
        }
    }

    private fun finishFinalization(result: Result<Unit>, onResult: (Result<Unit>) -> Unit) {
        isFinalizing = false
        onResult(result)
    }

    private fun updateGuestsRealtime(guests: List<BookingGuest>) {
        val currentPersons = _persons.value.orEmpty()
        if (currentPersons.isEmpty() || guests.isEmpty()) return

        val guestMap = guests.associateBy { it.id }
        var changed = false
        val updated = currentPersons.map { person ->
            val match = guestMap[person.guestId]
            if (match != null && (match.paid != person.isPaid || match.shareAmount != person.shareAmount)) {
                changed = true
                person.copy(isPaid = match.paid, shareAmount = match.shareAmount)
            } else {
                person
            }
        }

        if (changed) {
            _persons.postValue(updated)
            val allPaidNow = updated.isNotEmpty() && updated.all { it.isPaid }
            _allPaid.postValue(allPaidNow)
        }
    }

    fun initialize(bookingId: String, initialTotal: Long) {
        currentBookingId = bookingId
        _isLoading.value = true
        _errorMessage.value = null

        repository.loadBookingAndOrderItems(bookingId) { result ->
            result.onSuccess { (booking, items) ->
                resolvedBooking = booking
                _orderItems.postValue(items)

                val totalDishes = items.sumOf { it.qty * it.unitPrice }
                val deposit = if (booking.depositAmount > 0L) booking.depositAmount else 100_000L
                val applyDiscount: (Long) -> Unit = { voucherDiscount ->
                    val basePayable = if (initialTotal > 0L) initialTotal else maxOf(0L, totalDishes - deposit)
                    val finalTotal = maxOf(0L, basePayable - voucherDiscount)
                    _totalPayable.postValue(finalTotal)

                    repository.getExistingGuests(bookingId) { guestResult ->
                        _isLoading.postValue(false)
                        val existingGuests = guestResult.getOrDefault(emptyList())
                        val hostGuest = existingGuests.firstOrNull { it.userId == booking.userId }
                            ?: BookingGuest(
                                id = "BG_${booking.id}_HOST",
                                bookingId = booking.id,
                                userId = booking.userId,
                                userName = "Chủ đơn",
                                status = "host"
                            )
                        val participants = listOf(hostGuest) + existingGuests.filter { it.id != hostGuest.id && it.userId != booking.userId }
                        val count = maxOf(2, participants.size)
                        _guestCount.postValue(count)

                        val participantIndexByUserId = participants.mapIndexedNotNull { index, guest ->
                            guest.userId.takeIf { it.isNotBlank() }?.let { it to index }
                        }.toMap()
                        val defaultAssignments = items.associate { item ->
                            item.id to (participantIndexByUserId[item.userId]?.coerceIn(0, count - 1) ?: 0)
                        }
                        _itemAssignments.postValue(defaultAssignments)

                        buildPersonsList(count, finalTotal, MODE_EQUAL, participants, items, defaultAssignments)
                    }
                }

                if (booking.voucherId.isBlank()) {
                    applyDiscount(0L)
                } else {
                    voucherRepository.get(booking.voucherId) { voucherResult ->
                        val discount = voucherResult.getOrNull()?.let {
                            voucherRepository.calculateDiscount(it, totalDishes)
                        } ?: 0L
                        applyDiscount(discount)
                    }
                }
            }.onFailure { err ->
                _isLoading.postValue(false)
                _errorMessage.postValue(err.message ?: "Không thể tải thông tin đơn đặt bàn")
            }
        }
    }

    fun setMode(newMode: String) {
        if (_mode.value == newMode) return
        _mode.value = newMode
        recalculateShares()
    }

    fun changeGuestCount(delta: Int) {
        val current = _guestCount.value ?: 2
        val updated = (current + delta).coerceIn(2, 20)
        if (updated == current) return

        _guestCount.value = updated

        // Adjust item assignments if any item was assigned to an index >= updated
        val currentAssignments = _itemAssignments.value.orEmpty().toMutableMap()
        for ((itemId, personIdx) in currentAssignments) {
            if (personIdx >= updated) {
                currentAssignments[itemId] = 0
            }
        }
        _itemAssignments.value = currentAssignments

        recalculateShares()
    }

    fun assignDish(dishId: String, personIndex: Int) {
        val currentAssignments = _itemAssignments.value.orEmpty().toMutableMap()
        currentAssignments[dishId] = personIndex
        _itemAssignments.value = currentAssignments
        recalculateShares()
    }

    private fun recalculateShares() {
        val count = _guestCount.value ?: 2
        val total = _totalPayable.value ?: 0L
        val currentMode = _mode.value ?: MODE_EQUAL
        val items = _orderItems.value.orEmpty()
        val assignments = _itemAssignments.value.orEmpty()
        val existingPersons = _persons.value.orEmpty()

        buildPersonsList(count, total, currentMode, emptyList(), items, assignments, existingPersons)
    }

    private fun buildPersonsList(
        numPersons: Int,
        total: Long,
        mode: String,
        existingGuests: List<BookingGuest> = emptyList(),
        items: List<OrderItem> = _orderItems.value.orEmpty(),
        assignments: Map<String, Int> = _itemAssignments.value.orEmpty(),
        existingUiList: List<SplitPersonUiModel> = emptyList()
    ) {
        var remainderNoticeText: String? = null
        var itemErrorText: String? = null

        val shares: List<Long>
        if (mode == MODE_EQUAL) {
            shares = SplitBillCalculator.calculateEqualSplit(total, numPersons)
            val remainder = if (numPersons > 0) total % numPersons else 0L
            if (remainder > 0L) {
                remainderNoticeText = "Do chia tiền lẻ không tròn, người đầu tiên (chủ bàn) trả thêm $remainder đ tiền làm tròn."
            }
        } else {
            val calcResult = SplitBillCalculator.calculateItemSplit(items, assignments, numPersons, total)
            if (calcResult.isSuccess) {
                shares = calcResult.getOrDefault(emptyList())
            } else {
                shares = SplitBillCalculator.calculateEqualSplit(total, numPersons)
                itemErrorText = calcResult.exceptionOrNull()?.message
            }
        }

        _remainderNotice.postValue(remainderNoticeText)
        _itemAssignError.postValue(itemErrorText)

        // Map assigned dish names per person
        val assignedDishesPerPerson = MutableList(numPersons) { mutableListOf<String>() }
        if (mode == MODE_ITEMS) {
            for (item in items) {
                val pIdx = assignments[item.id]
                if (pIdx != null && pIdx in 0 until numPersons) {
                    assignedDishesPerPerson[pIdx].add("${item.qty}x ${item.name}")
                }
            }
        }

        val updatedPersons = mutableListOf<SplitPersonUiModel>()
        val guestsToSync = mutableListOf<BookingGuest>()

        for (i in 0 until numPersons) {
            val guestId = if (i < existingGuests.size) {
                existingGuests[i].id
            } else if (i < existingUiList.size) {
                existingUiList[i].guestId
            } else {
                "BG_${currentBookingId}_$i"
            }

            val isPaid = if (i < existingGuests.size) {
                existingGuests[i].paid
            } else if (i < existingUiList.size) {
                existingUiList[i].isPaid
            } else {
                false
            }

            val name = if (i == 0) {
                "Người 1 (Chủ bàn)"
            } else {
                "Người ${i + 1}"
            }

            val share = if (i < shares.size) shares[i] else 0L

            updatedPersons.add(
                SplitPersonUiModel(
                    guestId = guestId,
                    name = name,
                    userId = if (i < existingGuests.size) existingGuests[i].userId else "",
                    shareAmount = share,
                    isPaid = isPaid,
                    assignedDishNames = assignedDishesPerPerson[i]
                )
            )

            guestsToSync.add(
                BookingGuest(
                    id = guestId,
                    bookingId = currentBookingId,
                    userId = if (i < existingGuests.size) existingGuests[i].userId else "",
                    status = if (i == 0) "host" else "joined",
                    shareAmount = share,
                    paid = isPaid
                )
            )
        }

        _persons.postValue(updatedPersons)

        val allPaidNow = updatedPersons.isNotEmpty() && updatedPersons.all { it.isPaid }
        _allPaid.postValue(allPaidNow)

        // Đồng bộ danh sách bookingGuests xuống Firestore
        repository.syncGuestsList(currentBookingId, guestsToSync) {}
    }

    /**
     * Xác nhận thanh toán phần tiền (shareAmount) của một người:
     * - Chống double-tap: kiểm tra doc bookingGuests xem đã paid chưa
     * - Tạo 1 bản ghi Payment type = "split"
     * - Cập nhật paid = true
     * - Kiểm tra nếu toàn bộ người chia đã thanh toán xong -> đổi bookings.status = "PAID"
     * Trả về Boolean (true nếu tất cả đã thanh toán xong, false nếu còn người chưa thanh toán).
     */
    fun payPersonShare(
        person: SplitPersonUiModel,
        method: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val currentList = _persons.value.orEmpty().toMutableList()
        val index = currentList.indexOfFirst { it.guestId == person.guestId }
        if (index == -1) {
            onResult(false, "Không tìm thấy người cần thanh toán")
            return
        }

        val target = currentList[index]
        if (target.isPaid) {
            onResult(false, "Phần này đã được thanh toán")
            return
        }
        if (target.isProcessing) {
            return
        }

        currentList[index] = target.copy(isProcessing = true)
        _persons.value = currentList

        val allIds = currentList.map { it.guestId }

        repository.payShare(
            bookingId = currentBookingId,
            guestId = target.guestId,
            userId = target.userId,
            amount = target.shareAmount,
            method = method,
            allGuestIds = allIds
        ) { result ->
            result.onSuccess { allCompleted ->
                val refreshedList = _persons.value.orEmpty().toMutableList()
                val targetIdx = refreshedList.indexOfFirst { it.guestId == target.guestId }
                if (targetIdx != -1) {
                    refreshedList[targetIdx] = refreshedList[targetIdx].copy(
                        isPaid = true,
                        isProcessing = false
                    )
                    _persons.postValue(refreshedList)
                }

                _allPaid.postValue(allCompleted)
                onResult(true, null)
            }.onFailure { err ->
                val refreshedList = _persons.value.orEmpty().toMutableList()
                val targetIdx = refreshedList.indexOfFirst { it.guestId == target.guestId }
                if (targetIdx != -1) {
                    refreshedList[targetIdx] = refreshedList[targetIdx].copy(isProcessing = false)
                    _persons.postValue(refreshedList)
                }
                val msg = if (err.message == "ALREADY_PAID") "Phần này đã được thanh toán" else (err.message ?: "Lỗi xử lý thanh toán")
                onResult(false, msg)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopObserving()
    }
}
