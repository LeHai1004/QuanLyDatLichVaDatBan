package com.ute.quanlydatban.viewmodel

import android.os.CountDownTimer
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.OrderItem
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.data.model.Voucher
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.data.repository.OrderRepository
import com.ute.quanlydatban.data.repository.PaymentRepository
import com.ute.quanlydatban.data.repository.VoucherRepository
import com.ute.quanlydatban.util.calculateOrderPriceBreakdown
import java.util.Locale

data class PaymentBreakdown(
    val subtotal: Long,
    val voucherDiscount: Long,
    val totalBill: Long,
    val deposit: Long,
    val depositApplied: Long,
    val depositExcess: Long,
    val remaining: Long
)

class PaymentViewModel(
    private val paymentRepository: PaymentRepository = PaymentRepository(),
    private val bookingRepository: BookingRepository = BookingRepository(),
    private val orderRepository: OrderRepository = OrderRepository()
) : ViewModel() {

    companion object {
        private const val TAG = "PaymentViewModel"
        const val HOLD_TIME_MS = 10 * 60 * 1000L // 10 phút
        const val ERROR_QR_TABLE_LOAD = "QR_TABLE_LOAD_FAILED"
        const val ERROR_QR_ORDER_ITEMS_LOAD = "QR_ORDER_ITEMS_LOAD_FAILED"
    }

    private val _booking = MutableLiveData<Booking?>()
    val booking: LiveData<Booking?> = _booking

    private val _restaurant = MutableLiveData<Restaurant?>()
    val restaurant: LiveData<Restaurant?> = _restaurant

    private val _bookingTable = MutableLiveData<DiningTable?>()
    val bookingTable: LiveData<DiningTable?> = _bookingTable

    private val _orderItems = MutableLiveData<List<OrderItem>>(emptyList())
    val orderItems: LiveData<List<OrderItem>> = _orderItems

    private val voucherRepository = VoucherRepository()

    private val _selectedVoucher = MutableLiveData<Voucher?>()
    val selectedVoucher: LiveData<Voucher?> = _selectedVoucher

    private val _voucherDiscount = MutableLiveData<Long>(0L)
    val voucherDiscount: LiveData<Long> = _voucherDiscount

    private val _remainingTimeFormatted = MutableLiveData<String>("10:00")
    val remainingTimeFormatted: LiveData<String> = _remainingTimeFormatted

    private val _isExpired = MutableLiveData<Boolean>(false)
    val isExpired: LiveData<Boolean> = _isExpired

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _isVoucherSaving = MutableLiveData<Boolean>(false)
    val isVoucherSaving: LiveData<Boolean> = _isVoucherSaving

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private val _isPaymentSuccess = MutableLiveData<Boolean>(false)
    val isPaymentSuccess: LiveData<Boolean> = _isPaymentSuccess

    private var countDownTimer: CountDownTimer? = null
    private var qrDetailsBookingId = ""
    private var qrTableLookupKey = ""
    private var currentBookingId = ""
    private var hasLoadedOrderItems = false

    fun loadBookingDetailExtras(booking: Booking) {
        if (booking.id != qrDetailsBookingId) {
            qrDetailsBookingId = booking.id
            _orderItems.value = emptyList()
            orderRepository.getWhere("bookingId", booking.id) { result ->
                result.onSuccess { items ->
                    _orderItems.value = items.filter { it.source == OrderRepository.SOURCE_PRE }
                }.onFailure {
                    Log.e(TAG, "Lỗi tải món đặt trước: ${it.message}", it)
                    _errorMessage.value = ERROR_QR_ORDER_ITEMS_LOAD
                }
            }
        }

        loadBookingTable(booking)
    }

    fun loadBookingTable(booking: Booking) {
        val tableKey = "${booking.restaurantId}_${booking.tableId}"
        if (tableKey == qrTableLookupKey) return
        qrTableLookupKey = tableKey
        _bookingTable.value = null
        if (booking.restaurantId.isBlank() || booking.tableId.isBlank()) return

        bookingRepository.getTable(booking.restaurantId, booking.tableId) { result ->
            result.onSuccess { table ->
                _bookingTable.value = table
            }.onFailure {
                Log.e(TAG, "Lỗi tải bàn đặt: ${it.message}", it)
                _bookingTable.value = null
                _errorMessage.value = ERROR_QR_TABLE_LOAD
            }
        }
    }

    fun loadData(
        bookingId: String,
        restaurantId: String,
        recalculateVoucher: Boolean = true
    ) {
        currentBookingId = bookingId
        hasLoadedOrderItems = false
        if (bookingId.isBlank()) {
            _errorMessage.value = "Không tìm thấy mã đơn đặt bàn."
            return
        }

        _isLoading.value = true
        _errorMessage.value = null

        // Tải thông tin đơn đặt bàn
        paymentRepository.getBooking(bookingId) { result ->
            result.onSuccess { b ->
                _booking.value = b
                if (b != null) {
                    _voucherDiscount.value = b.voucherDiscountAmount.coerceAtLeast(0L)
                    val rId = if (restaurantId.isNotBlank()) restaurantId else b.restaurantId
                    if (rId.isNotBlank()) {
                        loadRestaurant(rId)
                    }
                    startCountdown(b.createdAt)
                    val selectedVoucher = _selectedVoucher.value
                    when {
                        selectedVoucher != null && b.voucherId != selectedVoucher.id ->
                            if (recalculateVoucher) applyVoucher(selectedVoucher, persistToBooking = true)
                        selectedVoucher == null && b.voucherId.isNotBlank() ->
                            loadVoucherForDisplay(b.voucherId)
                    }
                }
            }.onFailure { error ->
                Log.e(TAG, "Lỗi tải booking: ${error.message}", error)
                _errorMessage.value = "Không thể tải thông tin đơn đặt bàn."
            }
        }

        // Tải các món đã đặt trước
        orderRepository.getWhere("bookingId", bookingId) { orderResult ->
            _isLoading.value = false
            orderResult.onSuccess { items ->
                _orderItems.value = items
                hasLoadedOrderItems = true
                if (recalculateVoucher) {
                    _selectedVoucher.value?.let { applyVoucher(it, persistToBooking = true) }
                }
            }.onFailure { err ->
                Log.e(TAG, "Lỗi tải orderItems: ${err.message}", err)
            }
        }
    }

    private fun loadRestaurant(rId: String) {
        bookingRepository.getRestaurant(rId) { resResult ->
            resResult.onSuccess { res ->
                _restaurant.value = res
            }.onFailure { error ->
                Log.e(TAG, "Lỗi tải restaurant: ${error.message}", error)
            }
        }
    }

    /**
     * Bắt đầu đếm ngược 10 phút tính từ booking.createdAt.
     * Không bị reset lại khi mở lại màn hình.
     */
    fun startCountdown(createdAt: Long) {
        countDownTimer?.cancel()

        val now = System.currentTimeMillis()
        val safeCreatedAt = if (createdAt > 0) createdAt else now
        val expireTime = safeCreatedAt + HOLD_TIME_MS
        val remainingMs = expireTime - now

        if (remainingMs <= 0) {
            _remainingTimeFormatted.value = "00:00"
            handleExpired()
            return
        }

        countDownTimer = object : CountDownTimer(remainingMs, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val minutes = (millisUntilFinished / 1000) / 60
                val seconds = (millisUntilFinished / 1000) % 60
                _remainingTimeFormatted.value = String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }

            override fun onFinish() {
                _remainingTimeFormatted.value = "00:00"
                handleExpired()
            }
        }.start()
    }

    private fun handleExpired() {
        val currentBooking = _booking.value
        if (currentBooking != null && currentBooking.status == BookingStatus.PENDING.name) {
            _isExpired.value = true
            paymentRepository.markBookingExpired(currentBooking.id) { result ->
                result.onSuccess {
                    Log.i(TAG, "Đã cập nhật booking #${currentBooking.id} sang EXPIRED")
                }
            }
        }
    }

    /**
     * Xác nhận đã chuyển khoản cọc (Demo thủ công hoặc nhận kết quả)
     */
    fun confirmDeposit(bookingId: String, amount: Long) {
        if (_isExpired.value == true) {
            _errorMessage.value = "Thời gian giữ bàn đã hết. Vui lòng đặt lại bàn mới."
            return
        }
        if (_isVoucherSaving.value == true) {
            _errorMessage.value = "Đang lưu voucher vào đơn. Vui lòng thử lại sau giây lát."
            return
        }

        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty().ifEmpty { "GUEST_USER" }
        val voucherId = _selectedVoucher.value?.id.orEmpty()
        _isLoading.value = true
        _errorMessage.value = null

        paymentRepository.confirmDepositPayment(bookingId, userId, amount) { result ->
            result.onSuccess {
                val finishPayment = {
                    _isLoading.value = false
                    countDownTimer?.cancel()
                    _isPaymentSuccess.value = true
                }
                if (voucherId.isNotBlank()) {
                    voucherRepository.useVoucherTransaction(userId, voucherId, bookingId) { voucherResult ->
                        voucherResult.onFailure { error ->
                            Log.e(TAG, "Không thể đánh dấu voucher đã dùng: ${error.message}", error)
                        }
                        finishPayment()
                    }
                } else {
                    finishPayment()
                }
            }.onFailure { error ->
                _isLoading.value = false
                Log.e(TAG, "Lỗi confirmDeposit: ${error.message}", error)
                if (error.message?.contains("BOOKING_EXPIRED") == true) {
                    _isExpired.value = true
                    _errorMessage.value = "Thời gian giữ bàn đã hết hạn."
                } else {
                    _errorMessage.value = "Thanh toán cọc thất bại. Vui lòng thử lại."
                }
            }
        }
    }

    fun applyVoucher(voucher: Voucher, persistToBooking: Boolean = true) {
        _selectedVoucher.value = voucher
        val discount = voucherRepository.calculateDiscount(voucher, getSubtotalAmount())
        _voucherDiscount.value = discount
        if (!persistToBooking || currentBookingId.isBlank() || !hasLoadedOrderItems) return

        _isVoucherSaving.value = true
        bookingRepository.saveVoucherDetails(currentBookingId, voucher.id, discount) { result ->
            _isVoucherSaving.value = false
            result.onFailure { error ->
                _errorMessage.value = error.message ?: "Không thể lưu voucher vào đơn đặt bàn."
            }
        }
    }

    fun applyVoucherById(voucherId: String, persistToBooking: Boolean = true) {
        if (voucherId.isBlank()) return
        voucherRepository.get(voucherId) { result ->
            result.onSuccess { voucher ->
                if (voucher != null) {
                    applyVoucher(voucher, persistToBooking)
                }
            }
        }
    }

    fun applyVoucherByCode(code: String) {
        val raw = calculateRawTotalBill()
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val restId = _restaurant.value?.id.orEmpty()
        voucherRepository.applyVoucherCode(userId, code, raw, restId) { result ->
            result.onSuccess { voucher ->
                applyVoucher(voucher)
            }.onFailure { err ->
                _errorMessage.value = err.message ?: "Mã voucher không hợp lệ."
            }
        }
    }

    fun getSubtotalAmount(): Long {
        return _orderItems.value?.sumOf { it.qty * it.unitPrice } ?: 0L
    }

    fun calculateRawTotalBill(): Long {
        val subtotal = getSubtotalAmount()
        return if (subtotal > 0L) subtotal else getDepositAmount()
    }

    /**
     * Tính tổng hóa đơn (tiền món + cọc/phụ thu nếu có, đã trừ voucher)
     */
    fun calculateTotalBill(): Long {
        return calculateBreakdown().totalBill
    }

    fun getDepositAmount(): Long {
        val bookingDeposit = _booking.value?.depositAmount ?: 0L
        if (bookingDeposit > 0L) return bookingDeposit
        val restDeposit = _restaurant.value?.depositAmount ?: 0L
        if (restDeposit > 0L) return restDeposit
        return 100_000L
    }

    fun calculateRemainingAmount(): Long {
        return calculateBreakdown().remaining
    }

    fun calculateBreakdown(): PaymentBreakdown {
        val calculated = calculateOrderPriceBreakdown(
            subtotal = getSubtotalAmount(),
            voucherDiscount = _voucherDiscount.value ?: 0L,
            deposit = getDepositAmount()
        )
        return PaymentBreakdown(
            subtotal = calculated.subtotal,
            voucherDiscount = calculated.voucherDiscount,
            totalBill = calculated.total,
            deposit = calculated.deposit,
            depositApplied = calculated.depositApplied,
            depositExcess = calculated.depositExcess,
            remaining = calculated.remaining
        )
    }

    private fun loadVoucherForDisplay(voucherId: String) {
        voucherRepository.get(voucherId) { result ->
            result.onSuccess { voucher ->
                if (voucher != null && _booking.value?.voucherId == voucher.id) {
                    _selectedVoucher.value = voucher
                }
            }.onFailure { error ->
                Log.e(TAG, "Lỗi tải voucher của đơn: ${error.message}", error)
            }
        }
    }

    fun clearMessages() {
        _errorMessage.value = null
    }

    private var bookingListener: ListenerRegistration? = null

    fun startListeningBooking(bookingId: String) {
        if (bookingId.isBlank()) return
        _isLoading.value = true
        _errorMessage.value = null

        bookingListener?.remove()
        bookingListener = paymentRepository.observeBooking(
            bookingId = bookingId,
            onChange = { b ->
                _booking.value = b
                _isLoading.value = false
                if (b != null) {
                    _voucherDiscount.value = b.voucherDiscountAmount.coerceAtLeast(0L)
                    loadBookingDetailExtras(b)
                    if (b.restaurantId.isNotBlank() && _restaurant.value == null) {
                        loadRestaurant(b.restaurantId)
                        startCountdown(b.createdAt)
                    }
                } else {
                    _bookingTable.value = null
                    _orderItems.value = emptyList()
                    qrDetailsBookingId = ""
                    qrTableLookupKey = ""
                }
            },
            onError = { err ->
                _isLoading.value = false
                _errorMessage.value = err.message ?: "Không thể tải thông tin đơn đặt bàn."
            }
        )
    }

    fun stopListeningBooking() {
        bookingListener?.remove()
        bookingListener = null
    }

    override fun onCleared() {
        super.onCleared()
        countDownTimer?.cancel()
        stopListeningBooking()
    }

    class Factory(
        private val paymentRepo: PaymentRepository = PaymentRepository(),
        private val bookingRepo: BookingRepository = BookingRepository(),
        private val orderRepo: OrderRepository = OrderRepository()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PaymentViewModel(paymentRepo, bookingRepo, orderRepo) as T
        }
    }

}
