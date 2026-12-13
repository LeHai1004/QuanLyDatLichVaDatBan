package com.ute.quanlydatban.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingGuest
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.MenuItem
import com.ute.quanlydatban.data.model.OrderItem
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.data.repository.BookingGuestRepository
import com.ute.quanlydatban.data.repository.InviteFriendsValidator
import com.ute.quanlydatban.data.repository.RestaurantRepository
import com.ute.quanlydatban.data.repository.TableRepository
import com.ute.quanlydatban.data.repository.UserRepository
import com.ute.quanlydatban.ui.customer.invite.GuestUiModel

class InviteFriendsViewModel(
    private val guestRepository: BookingGuestRepository = BookingGuestRepository(),
    private val restaurantRepository: RestaurantRepository = RestaurantRepository(),
    private val userRepository: UserRepository = UserRepository(),
    private val tableRepository: TableRepository = TableRepository(),
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) : ViewModel() {

    fun getInviteConfirmationDetails(booking: Booking, onResult: (String, Long) -> Unit) {
        val maxGuests = (booking.guests.takeIf { it > 0L } ?: 2L)
        val finish: (String, List<BookingGuest>) -> Unit = { hostName, guests ->
            val joinedCount = guests.count { it.status == "accepted" } + 1L
            onResult(hostName, (maxGuests - joinedCount).coerceAtLeast(0L))
        }
        userRepository.getUserProfile(booking.userId) { userResult ->
            val hostName = userResult.getOrNull()?.name?.takeIf { it.isNotBlank() }.orEmpty()
            guestRepository.getGuestsForBooking(booking.id) { guestResult ->
                finish(hostName, guestResult.getOrDefault(emptyList()))
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return InviteFriendsViewModel() as T
            }
        }
    }

    private var guestListener: ListenerRegistration? = null
    private var orderItemsListener: ListenerRegistration? = null

    private var currentBooking: Booking? = null
    private var currentInviteCode: String = ""
    private var currentHostName: String = ""
    private var currentGuestsList: List<BookingGuest> = emptyList()
    private var currentOrderItemsList: List<OrderItem> = emptyList()

    private val _booking = MutableLiveData<Booking?>()
    val booking: LiveData<Booking?> = _booking

    private val _restaurant = MutableLiveData<Restaurant?>()
    val restaurant: LiveData<Restaurant?> = _restaurant

    private val _bookingTable = MutableLiveData<DiningTable?>()
    val bookingTable: LiveData<DiningTable?> = _bookingTable

    private val _guests = MutableLiveData<List<GuestUiModel>>(emptyList())
    val guests: LiveData<List<GuestUiModel>> = _guests

    private val _inviteCode = MutableLiveData<String>("")
    val inviteCode: LiveData<String> = _inviteCode

    private val _shareContent = MutableLiveData<String>("")
    val shareContent: LiveData<String> = _shareContent

    private val _participantsCountText = MutableLiveData<String>("1/2")
    val participantsCountText: LiveData<String> = _participantsCountText

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    val currentUserId: String
        get() = auth.currentUser?.uid.orEmpty()

    fun initialize(bookingId: String, passedRestaurantId: String? = null) {
        if (bookingId.isBlank()) return

        _isLoading.value = true
        _errorMessage.value = null

        guestRepository.getBooking(bookingId) { result ->
            result.onSuccess { b ->
                if (b == null) {
                    _isLoading.postValue(false)
                    _errorMessage.postValue("Không tìm thấy thông tin đơn đặt bàn.")
                    return@onSuccess
                }

                currentBooking = b
                currentHostName = ""
                _booking.postValue(b)
                userRepository.getUserProfile(b.userId) { userResult ->
                    if (currentBooking?.id == b.id) {
                        currentHostName = userResult.getOrNull()?.name.orEmpty()
                        rebuildGuestsUi()
                    }
                }
                _bookingTable.postValue(null)
                tableRepository.getTable(b.restaurantId, b.tableId) { tableResult ->
                    _bookingTable.postValue(tableResult.getOrNull())
                }

                if (b.userId == currentUserId) {
                    guestRepository.ensureInviteCode(b) { inviteResult ->
                        inviteResult.onSuccess { code ->
                            currentInviteCode = code
                            _inviteCode.postValue(code)
                            _restaurant.value?.let { updateShareContent(b, it, code) }
                        }.onFailure { error ->
                            _errorMessage.postValue(error.message ?: "Không thể tải mã mời của đơn.")
                        }
                    }
                } else {
                    currentInviteCode = b.inviteCode
                    _inviteCode.postValue(b.inviteCode)
                }

                val resId = if (!passedRestaurantId.isNullOrBlank()) passedRestaurantId else b.restaurantId
                if (resId.isNotBlank()) {
                    restaurantRepository.get(resId) { resResult ->
                        resResult.onSuccess { res ->
                            _restaurant.postValue(res)
                            currentInviteCode.takeIf { it.isNotBlank() }?.let { updateShareContent(b, res, it) }
                        }
                    }
                }

                listenRealtimeData(b)
            }.onFailure { err ->
                _isLoading.postValue(false)
                _errorMessage.postValue(err.message ?: "Lỗi tải thông tin đơn đặt bàn")
            }
        }
    }

    private fun listenRealtimeData(b: Booking) {
        guestListener?.remove()
        orderItemsListener?.remove()

        guestListener = guestRepository.listenGuestsForBooking(b.id) { result ->
            result.onSuccess { guestsList ->
                currentGuestsList = guestsList
                rebuildGuestsUi()
            }
        }

        orderItemsListener = guestRepository.listenOrderItemsForBooking(b.id) { result ->
            _isLoading.postValue(false)
            result.onSuccess { itemsList ->
                currentOrderItemsList = itemsList
                rebuildGuestsUi()
            }
        }
    }

    private fun rebuildGuestsUi() {
        val b = currentBooking ?: return
        val uiList = mutableListOf<GuestUiModel>()

        // 1. Chủ đơn
        val hostItems = currentOrderItemsList.filter { it.userId == b.userId || it.userId.isBlank() }
        val isCurrentUserHost = b.userId == currentUserId

        uiList.add(
            GuestUiModel(
                id = "HOST_${b.id}",
                userId = b.userId,
                name = currentHostName,
                status = "accepted",
                isHost = true,
                isCurrentUserHost = isCurrentUserHost,
                isCurrentUser = isCurrentUserHost,
                orderedDishes = formatDishList(hostItems)
            )
        )

        // 2. Những người được mời
        for (guest in currentGuestsList) {
            val guestItems = currentOrderItemsList.filter { it.userId == guest.userId && guest.userId.isNotBlank() }

            val displayName = guest.userName.ifBlank { "Khách mời" }

            uiList.add(
                GuestUiModel(
                    id = guest.id,
                    userId = guest.userId,
                    name = displayName,
                    avatarUrl = guest.avatarUrl,
                    status = guest.status,
                    isHost = false,
                    isCurrentUser = guest.userId == currentUserId,
                    orderedDishes = formatDishList(guestItems)
                )
            )
        }

        _guests.postValue(uiList)

        val acceptedCount = currentGuestsList.count { it.status == "accepted" } + 1
        val maxGuests = if (b.guests > 0) b.guests else 2L
        _participantsCountText.postValue("$acceptedCount/$maxGuests")
    }

    private fun formatDishList(items: List<OrderItem>): List<Pair<Long, String>> = items
        .groupBy { it.name }
        .map { (name, sameDish) -> sameDish.sumOf { it.qty } to name }

    private fun updateShareContent(b: Booking, res: Restaurant?, code: String) {
        val resName = res?.name ?: "nhà hàng"
        val time = b.time
        val date = b.date
        val content = "Mình mời bạn tham gia bữa ăn tại $resName vào lúc $time ngày $date! Nhập mã mời: $code (hoặc ${b.id}) trong ứng dụng BookTable nhé!"
        _shareContent.postValue(content)
    }

    fun findAndValidateInviteCode(
        rawCode: String,
        onResult: (Booking?, Restaurant?, String?) -> Unit
    ) {
        val code = rawCode.trim()
        if (code.isBlank()) {
            onResult(null, null, "Mã mời không tồn tại hoặc không hợp lệ.")
            return
        }

        guestRepository.findBookingByCode(code) { result ->
            result.onSuccess { foundBooking ->
                if (foundBooking == null) {
                    onResult(null, null, "Mã mời không tồn tại hoặc không hợp lệ.")
                    return@onSuccess
                }

                guestRepository.getGuestsForBooking(foundBooking.id) { guestSnapResult ->
                    if (guestSnapResult.isFailure) {
                        onResult(foundBooking, null, "Không thể kiểm tra người tham gia đơn. Vui lòng thử lại.")
                        return@getGuestsForBooking
                    }
                    val guests = guestSnapResult.getOrDefault(emptyList())
                    val validation = InviteFriendsValidator.validateJoinEligibility(
                        foundBooking,
                        guests,
                        currentUserId
                    )

                    if (validation.isFailure) {
                        val errorType = validation.exceptionOrNull()?.message.orEmpty()
                        if (errorType == "SELF_INVITE") {
                            onResult(foundBooking, null, "SELF_INVITE")
                            return@getGuestsForBooking
                        }
                        if (errorType == "ALREADY_JOINED") {
                            onResult(foundBooking, null, "ALREADY_ACCEPTED")
                            return@getGuestsForBooking
                        }
                        val msg = when (errorType) {
                            "NOT_LOGGED_IN" -> "Vui lòng đăng nhập để tham gia đơn đặt bàn."
                            "SELF_INVITE" -> "Bạn là chủ của đơn đặt bàn này."
                            "BOOKING_CANCELLED" -> "Đơn đặt bàn này đã bị hủy."
                            "BOOKING_EXPIRED" -> "Đơn đặt bàn này đã hết hạn."
                            "BOOKING_PAID" -> "Đơn đặt bàn này đã thanh toán."
                            "NOT_OPEN" -> "Đơn đặt bàn này chưa hoàn tất hoặc không còn nhận khách mời."
                            "ALREADY_JOINED" -> "Bạn đã tham gia đơn đặt bàn này rồi."
                            "FULL" -> "Đơn đặt bàn đã đủ số lượng khách."
                            else -> "Mã mời không tồn tại hoặc không hợp lệ."
                        }
                        onResult(foundBooking, null, msg)
                        return@getGuestsForBooking
                    }

                    // Tải thông tin quán
                    restaurantRepository.get(foundBooking.restaurantId) { resResult ->
                        val res = resResult.getOrNull()
                        onResult(foundBooking, res, null)
                    }
                }
            }.onFailure {
                onResult(null, null, "Không thể tìm mã mời. Vui lòng thử lại.")
            }
        }
    }

    fun acceptInvite(
        booking: Booking,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (currentUserId.isBlank()) {
            onResult(false, "Vui lòng đăng nhập để tham gia đơn đặt bàn.")
            return
        }

        userRepository.getUserProfile(currentUserId) { uResult ->
            val user = uResult.getOrNull()
            val userName = user?.name ?: "Bạn bè"
            val avatarUrl = user?.avatarUrl.orEmpty()

            guestRepository.acceptInvitation(booking, currentUserId, userName, avatarUrl) { joinResult ->
                joinResult.onSuccess {
                    onResult(true, null)
                }.onFailure { err ->
                    val msg = when (err.message) {
                        "ALREADY_JOINED" -> "Bạn đã tham gia đơn đặt bàn này rồi."
                        "FULL" -> "Đơn đặt bàn đã đủ số lượng khách."
                        "NOT_OPEN" -> "Đơn đặt bàn này hiện không còn nhận khách mời."
                        "BOOKING_CANCELLED" -> "Đơn đặt bàn này đã bị hủy."
                        "BOOKING_EXPIRED" -> "Đơn đặt bàn này đã hết hạn."
                        "BOOKING_PAID" -> "Đơn đặt bàn này đã thanh toán."
                        "SELF_INVITE" -> "Bạn là chủ của đơn đặt bàn này."
                        else -> err.message ?: "Lỗi tham gia đơn đặt bàn"
                    }
                    onResult(false, msg)
                }
            }
        }
    }

    fun declineInvite(
        bookingId: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        if (currentUserId.isBlank()) {
            onResult(false, "Chưa đăng nhập")
            return
        }

        guestRepository.declineInvitation(bookingId, currentUserId) { result ->
            result.onSuccess {
                onResult(true, null)
            }.onFailure { err ->
                onResult(false, err.message ?: "Lỗi từ chối lời mời")
            }
        }
    }

    fun addMyOrderItem(
        menuItem: MenuItem,
        qty: Long,
        onResult: (Boolean, String?) -> Unit
    ) {
        val b = currentBooking
        if (b == null) {
            onResult(false, "Chưa tải thông tin đơn đặt bàn")
            return
        }

        userRepository.getUserProfile(currentUserId) { uResult ->
            val user = uResult.getOrNull()
            val userName = user?.name ?: "Khách mời"

            guestRepository.addGuestOrderItem(b.id, menuItem, qty, currentUserId, userName) { result ->
                result.onSuccess {
                    onResult(true, null)
                }.onFailure { err ->
                    onResult(false, err.message ?: "Lỗi thêm món ăn")
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        guestListener?.remove()
        orderItemsListener?.remove()
    }
}
