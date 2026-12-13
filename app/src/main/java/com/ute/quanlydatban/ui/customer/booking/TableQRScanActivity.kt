package com.ute.quanlydatban.ui.customer.booking

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.repository.OrderRepository
import com.ute.quanlydatban.databinding.ActivityTableQrScanBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.CheckInViewModel

class TableQRScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTableQrScanBinding
    private var bookingId: String = ""
    private var restaurantId: String = ""
    private var activeBooking: Booking? = null
    private var invalidBookingHandled = false
    private var orderItemsListener: ListenerRegistration? = null
    private val orderRepository = OrderRepository()

    private val checkInViewModel by lazy {
        ViewModelProvider(this, CheckInViewModel.Factory())[CheckInViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityTableQrScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        restaurantId = intent.getStringExtra(EXTRA_RESTAURANT_ID).orEmpty()
        binding.tvTitle.setText(R.string.table_quick_actions_title)
        binding.tvSubtitle.setText(R.string.table_quick_actions_subtitle)
        setupListeners()
        observeBookingDetails()

        if (bookingId.isBlank() || restaurantId.isBlank()) {
            rejectUnavailableBooking()
        } else {
            checkInViewModel.loadDetails(bookingId, restaurantId)
        }
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnOrderForMyTable.setOnClickListener {
            activeBooking?.takeIf { BookingStatus.from(it.status) == BookingStatus.SERVING }
                ?.let(::openTableOrder)
        }
        binding.btnCallStaff.setOnClickListener {
            val booking = activeBooking?.takeIf { BookingStatus.from(it.status) == BookingStatus.SERVING }
                ?: return@setOnClickListener
            CustomerServiceRequestBottomSheet.newInstance(booking.id, booking.restaurantId)
                .show(supportFragmentManager, SERVICE_REQUEST_SHEET_TAG)
        }
        binding.btnTrackOrder.setOnClickListener {
            val booking = activeBooking?.takeIf { BookingStatus.from(it.status) == BookingStatus.SERVING }
                ?: return@setOnClickListener
            startActivity(Intent(this, OrderTrackingActivity::class.java).apply {
                putExtra(OrderTrackingActivity.EXTRA_BOOKING_ID, booking.id)
                putExtra(OrderTrackingActivity.EXTRA_RESTAURANT_ID, booking.restaurantId)
            })
        }
    }

    private fun observeBookingDetails() {
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        checkInViewModel.booking.observe(this) { booking ->
            if (booking == null) return@observe
            if (booking.userId != userId || booking.restaurantId != restaurantId ||
                booking.tableId.isBlank() || BookingStatus.from(booking.status) != BookingStatus.SERVING
            ) {
                rejectUnavailableBooking()
                return@observe
            }
            activeBooking = booking
            binding.llQuickActions.visibility = android.view.View.VISIBLE
            binding.cardTableInfo.visibility = android.view.View.VISIBLE
            binding.tvServingBadge.visibility = android.view.View.VISIBLE
        }
        checkInViewModel.restaurant.observe(this) { restaurant ->
            val name = restaurant?.name?.trim().orEmpty()
            binding.tvRestaurantName.text = name
            binding.tvRestaurantName.visibility = if (name.isBlank()) android.view.View.GONE else android.view.View.VISIBLE
        }
        checkInViewModel.table.observe(this) { table ->
            val currentTable = table?.takeIf { it.id == activeBooking?.tableId }
            if (currentTable != null && currentTable.name.isNotBlank() && currentTable.floor > 0) {
                binding.tvActiveTableLabel.text = getString(
                    R.string.active_bookings_table_format,
                    currentTable.name,
                    currentTable.floor
                )
                binding.tvActiveTableLabel.visibility = android.view.View.VISIBLE
            }
        }
        checkInViewModel.errorMessage.observe(this) { error ->
            if (!error.isNullOrBlank()) rejectUnavailableBooking()
        }
    }

    private fun rejectUnavailableBooking() {
        if (invalidBookingHandled || isFinishing) return
        invalidBookingHandled = true
        SnackbarHelper.show(binding.root, getString(R.string.table_qr_scan_no_active_booking))
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (bookingId.isNotBlank()) {
            orderItemsListener?.remove()
            orderItemsListener = orderRepository.listenOrderItemsForBooking(bookingId) { result ->
                result.onSuccess { items ->
                    val waitingCount = items.count {
                        OrderItemStatus.from(it.status) != OrderItemStatus.SERVED
                    }
                    binding.tvTrackOrderSubtitle.text = if (waitingCount > 0) {
                        getString(R.string.table_actions_track_waiting_format, waitingCount)
                    } else {
                        getString(R.string.table_actions_track_empty)
                    }
                }
            }
        }
    }

    override fun onStop() {
        orderItemsListener?.remove()
        orderItemsListener = null
        super.onStop()
    }

    private fun openTableOrder(booking: Booking) {
        startActivity(android.content.Intent(this, TableOrderActivity::class.java).apply {
            putExtra(TableOrderActivity.EXTRA_BOOKING_ID, booking.id)
            putExtra(TableOrderActivity.EXTRA_RESTAURANT_ID, booking.restaurantId)
            putExtra(TableOrderActivity.EXTRA_TABLE_ID, booking.tableId)
        })
    }

    companion object {
        private const val SERVICE_REQUEST_SHEET_TAG = "table_service_request"
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
        const val EXTRA_QUICK_ACTIONS_ONLY = "extra_quick_actions_only"
    }
}
