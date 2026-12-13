package com.ute.quanlydatban.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.data.repository.BookingGuestRepository
import com.ute.quanlydatban.data.repository.UserRepository
import com.ute.quanlydatban.util.isBookingOverdue

class HistoryViewModel(
    private val bookingRepository: BookingRepository = BookingRepository(),
    private val bookingGuestRepository: BookingGuestRepository = BookingGuestRepository(),
    private val userRepository: UserRepository = UserRepository()
) : ViewModel() {

    companion object {
        const val TAB_UPCOMING = 0
        const val TAB_COMPLETED = 1
        const val TAB_CANCELLED = 2
    }

    private val _currentTab = MutableLiveData<Int>(TAB_UPCOMING)
    val currentTab: LiveData<Int> = _currentTab

    private val _isLoading = MutableLiveData<Boolean>(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    private val _allBookings = MutableLiveData<List<Booking>>(emptyList())
    val allBookings: LiveData<List<Booking>> = _allBookings

    private val _upcomingBookings = MutableLiveData<List<Booking>>(emptyList())
    val upcomingBookings: LiveData<List<Booking>> = _upcomingBookings

    private val _completedBookings = MutableLiveData<List<Booking>>(emptyList())
    val completedBookings: LiveData<List<Booking>> = _completedBookings

    private val _cancelledBookings = MutableLiveData<List<Booking>>(emptyList())
    val cancelledBookings: LiveData<List<Booking>> = _cancelledBookings

    // Cache tên nhà hàng theo restaurantId
    private val _restaurantsCache = MutableLiveData<Map<String, Restaurant>>(emptyMap())
    val restaurantsCache: LiveData<Map<String, Restaurant>> = _restaurantsCache

    private val _joinedBookingIds = MutableLiveData<Set<String>>(emptySet())
    val joinedBookingIds: LiveData<Set<String>> = _joinedBookingIds

    private val _joinedHostNames = MutableLiveData<Map<String, String>>(emptyMap())
    val joinedHostNames: LiveData<Map<String, String>> = _joinedHostNames

    private val _joinedBookings = MutableLiveData<List<Booking>>(emptyList())
    val joinedBookingsLiveData: LiveData<List<Booking>> = _joinedBookings

    private val _tablesCache = MutableLiveData<Map<String, DiningTable>>(emptyMap())
    val tablesCache: LiveData<Map<String, DiningTable>> = _tablesCache

    private var listenerRegistration: ListenerRegistration? = null
    private var guestListenerRegistration: ListenerRegistration? = null
    private var ownBookings: List<Booking> = emptyList()
    private var joinedBookingsList: List<Booking> = emptyList()
    private var guestFetchGeneration = 0
    private var ownBookingsLoaded = false
    private var guestBookingsLoaded = false

    fun selectTab(tabIndex: Int) {
        _currentTab.value = tabIndex
    }

    fun loadUserBookings() {
        val userId = FirebaseAuth.getInstance().currentUser?.uid
        if (userId.isNullOrBlank()) {
            _allBookings.value = emptyList()
            _upcomingBookings.value = emptyList()
            _completedBookings.value = emptyList()
            _cancelledBookings.value = emptyList()
            _joinedBookingIds.value = emptySet()
            _joinedHostNames.value = emptyMap()
            return
        }

        _isLoading.value = true
        ownBookingsLoaded = false
        guestBookingsLoaded = false
        _errorMessage.value = null

        listenerRegistration?.remove()
        guestListenerRegistration?.remove()
        listenerRegistration = bookingRepository.listenWhere("userId", userId) { result ->
            result.onSuccess { list ->
                ownBookings = list
                ownBookingsLoaded = true
                _isLoading.value = !guestBookingsLoaded
                mergeAndDisplayBookings()
            }.onFailure { error ->
                _isLoading.value = false
                _errorMessage.value = "Không thể tải lịch sử đặt bàn. Vui lòng thử lại."
            }
        }
        guestListenerRegistration = bookingGuestRepository.listenAcceptedGuestsForUser(userId) { result ->
            result.onSuccess { guests ->
                val bookingIds = guests.map { it.bookingId }.filter { it.isNotBlank() }.distinct()
                val generation = ++guestFetchGeneration
                if (bookingIds.isEmpty()) {
                    joinedBookingsList = emptyList()
                    guestBookingsLoaded = true
                    _joinedHostNames.value = emptyMap()
                    _isLoading.value = !ownBookingsLoaded
                    mergeAndDisplayBookings()
                    return@onSuccess
                }

                val loaded = mutableListOf<Booking>()
                var pending = bookingIds.size
                bookingIds.forEach { bookingId ->
                    bookingRepository.get(bookingId) { bookingResult ->
                        if (generation != guestFetchGeneration) return@get
                        bookingResult.getOrNull()?.let { booking ->
                            if (booking.userId != userId) loaded.add(booking)
                        }
                        pending -= 1
                        if (pending == 0) {
                            joinedBookingsList = loaded
                            guestBookingsLoaded = true
                            loadJoinedHostNames(loaded, generation)
                            _isLoading.value = !ownBookingsLoaded
                            mergeAndDisplayBookings()
                        }
                    }
                }
            }.onFailure { error ->
                _isLoading.value = false
                _errorMessage.value = "Không thể tải các đơn đã tham gia. Vui lòng thử lại."
            }
        }
    }

    private fun mergeAndDisplayBookings() {
        val ownIds = ownBookings.map { it.id }.toSet()
        val guestOnly = joinedBookingsList.filterNot { it.id in ownIds }
        _joinedBookings.value = guestOnly
        _joinedBookingIds.value = guestOnly.map { it.id }.toSet()
        val merged = (ownBookings + guestOnly).distinctBy { it.id }.sortedByDescending { it.createdAt }
        _allBookings.value = merged
        partitionBookings(merged)
        fetchRestaurantInfo(merged)
        fetchTableInfo(merged)
    }

    private fun fetchTableInfo(bookings: List<Booking>) {
        val cache = _tablesCache.value.orEmpty().toMutableMap()
        bookings.filter {
            it.restaurantId.isNotBlank() && it.tableId.isNotBlank() && cache[it.id]?.id != it.tableId
        }
            .forEach { booking ->
                bookingRepository.getTable(booking.restaurantId, booking.tableId) { result ->
                    result.getOrNull()?.let { table ->
                        cache[booking.id] = table
                        _tablesCache.value = cache.toMap()
                    }
                }
            }
    }

    private fun loadJoinedHostNames(bookings: List<Booking>, generation: Int) {
        val names = mutableMapOf<String, String>()
        var pending = bookings.size
        if (pending == 0) {
            _joinedHostNames.value = emptyMap()
            return
        }
        bookings.forEach { booking ->
            userRepository.getUserProfile(booking.userId) { result ->
                if (generation != guestFetchGeneration) return@getUserProfile
                result.getOrNull()?.name?.takeIf { it.isNotBlank() }?.let { names[booking.id] = it }
                pending -= 1
                if (pending == 0) _joinedHostNames.value = names.toMap()
            }
        }
    }

    fun partitionBookings(list: List<Booking>) {
        val upcoming = mutableListOf<Booking>()
        val completed = mutableListOf<Booking>()
        val cancelled = mutableListOf<Booking>()

        for (booking in list) {
            when (booking.status) {
                BookingStatus.PENDING.name,
                BookingStatus.WAITING.name -> {
                    if (isBookingOverdue(booking)) {
                        cancelled.add(booking)
                    } else {
                        upcoming.add(booking)
                    }
                }
                BookingStatus.CONFIRMED.name,
                BookingStatus.CHECKED_IN.name,
                BookingStatus.SERVING.name -> upcoming.add(booking)

                BookingStatus.PAID.name,
                BookingStatus.COMPLETED.name -> completed.add(booking)

                BookingStatus.CANCELLED.name,
                BookingStatus.REJECTED.name,
                BookingStatus.EXPIRED.name,
                BookingStatus.NO_SHOW.name -> cancelled.add(booking)

                else -> upcoming.add(booking)
            }
        }

        _upcomingBookings.value = upcoming
        _completedBookings.value = completed
        _cancelledBookings.value = cancelled
    }

    private fun fetchRestaurantInfo(bookings: List<Booking>) {
        val neededIds = bookings.map { it.restaurantId }.filter { it.isNotBlank() }.distinct()
        val currentCache = _restaurantsCache.value.orEmpty().toMutableMap()
        val missingIds = neededIds.filter { !currentCache.containsKey(it) }

        if (missingIds.isEmpty()) return

        for (resId in missingIds) {
            bookingRepository.getRestaurant(resId) { resResult ->
                resResult.onSuccess { restaurant ->
                    if (restaurant != null) {
                        currentCache[resId] = restaurant
                        _restaurantsCache.value = currentCache
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        listenerRegistration?.remove()
        guestListenerRegistration?.remove()
    }
}
