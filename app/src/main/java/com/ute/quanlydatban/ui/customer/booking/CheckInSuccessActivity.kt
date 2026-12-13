package com.ute.quanlydatban.ui.customer.booking

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import com.ute.quanlydatban.R
import com.ute.quanlydatban.MainActivity
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.databinding.ActivityCheckInSuccessBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.CheckInViewModel

class CheckInSuccessActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCheckInSuccessBinding

    private val viewModel by lazy {
        ViewModelProvider(this, CheckInViewModel.Factory())[CheckInViewModel::class.java]
    }

    private var bookingId: String = ""
    private var restaurantId: String = ""
    private var canOrderAtTable: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityCheckInSuccessBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        initIntentData()
        setupListeners()
        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        if (bookingId.isNotBlank()) viewModel.loadDetails(bookingId, restaurantId)
    }

    private fun initIntentData() {
        bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        restaurantId = intent.getStringExtra(EXTRA_RESTAURANT_ID).orEmpty()

        if (bookingId.isNotBlank()) {
            val code = "BT$bookingId".take(12)
            binding.tvBookingCode.text = code
        }
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener {
            startActivity(android.content.Intent(this, MainActivity::class.java).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_NAVIGATE_TO, MainActivity.DESTINATION_CUSTOMER_HOME)
            })
            finish()
        }

        // Nút "Xem đường đến bàn" -> Mở IndoorMapActivity (T19)
        binding.btnViewMap.setOnClickListener {
            val intent = android.content.Intent(this, IndoorMapActivity::class.java).apply {
                putExtra(IndoorMapActivity.EXTRA_BOOKING_ID, bookingId)
                putExtra(IndoorMapActivity.EXTRA_RESTAURANT_ID, restaurantId)
            }
            startActivity(intent)
        }

        // Nút "Quét QR bàn gọi món" (T26)
        binding.btnTableQr.setOnClickListener {
            if (!canOrderAtTable) return@setOnClickListener
            val intent = android.content.Intent(this, TableQRScanActivity::class.java).apply {
                putExtra(TableQRScanActivity.EXTRA_BOOKING_ID, bookingId)
                putExtra(TableQRScanActivity.EXTRA_RESTAURANT_ID, restaurantId)
                putExtra(TableQRScanActivity.EXTRA_QUICK_ACTIONS_ONLY, true)
            }
            startActivity(intent)
        }
    }

    private fun observeViewModel() {
        viewModel.booking.observe(this) { b ->
            if (b != null) {
                canOrderAtTable = BookingStatus.from(b.status) == BookingStatus.SERVING
                binding.btnTableQr.visibility = if (canOrderAtTable) android.view.View.VISIBLE else android.view.View.GONE
                binding.tvOrderWaitStaff.visibility = if (canOrderAtTable) android.view.View.GONE else android.view.View.VISIBLE
                val code = "BT${b.id}".take(12)
                binding.tvBookingCode.text = code

                val guestsStr = getString(R.string.booking_guest_format, b.guests)
                val summary = listOf(b.time, guestsStr).filter { it.isNotBlank() }.joinToString(" · ")
                binding.tvTimeGuests.text = summary
                binding.tvBookingDate.text = b.date
            }
        }

        viewModel.restaurant.observe(this) { res ->
            if (res != null) {
                binding.tvHeaderWelcome.text = getString(R.string.checkin_success_welcome_header, res.name)
                binding.tvRestaurantWelcome.text = getString(R.string.checkin_success_restaurant_welcome, res.name)
            }
        }

        viewModel.table.observe(this) { tbl ->
            val roomName = if (tbl != null) {
                "${tbl.name} · Tầng ${tbl.floor}"
            } else {
                getString(R.string.table_type_room)
            }
            binding.tvBookedRoom.text = roomName
            binding.tvTableWaiting.text = getString(R.string.checkin_success_table_waiting_format, roomName)
        }

        viewModel.errorMessage.observe(this) { msg ->
            if (!msg.isNullOrBlank()) {
                SnackbarHelper.show(binding.root, msg)
                viewModel.clearError()
            }
        }
    }

    companion object {
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
    }
}
