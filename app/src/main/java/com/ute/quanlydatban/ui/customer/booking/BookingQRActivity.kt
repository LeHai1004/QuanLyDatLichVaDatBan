package com.ute.quanlydatban.ui.customer.booking

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.databinding.ActivityBookingQrBinding
import com.ute.quanlydatban.util.QrCodeGenerator
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.formatMoney
import com.ute.quanlydatban.viewmodel.PaymentViewModel

class BookingQRActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBookingQrBinding

    private val viewModel by lazy {
        ViewModelProvider(this, PaymentViewModel.Factory())[PaymentViewModel::class.java]
    }

    private var bookingId: String = ""
    private var restaurantId: String = ""
    private var hasStartedBookingLoad = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBookingQrBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        binding.llBottomActions.visibility = View.GONE
        setBookingContentVisible(false)
        initIntentData()
        setupListeners()
        observeViewModel()
    }

    override fun onStart() {
        super.onStart()
        if (bookingId.isNotBlank()) {
            hasStartedBookingLoad = true
            viewModel.startListeningBooking(bookingId)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopListeningBooking()
    }

    private fun initIntentData() {
        bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        restaurantId = intent.getStringExtra(EXTRA_RESTAURANT_ID).orEmpty()

        if (bookingId.isEmpty()) {
            showEmptyState()
            SnackbarHelper.show(binding.root, getString(R.string.qr_detail_error_missing_id))
            return
        }

        val bookingCode = "BT$bookingId".take(12)
        binding.tvBookingCode.text = bookingCode

        // Tạo QR Code vé ban đầu từ mã booking
        val qrBitmap = QrCodeGenerator.generateQrBitmap("BOOKTABLE_TICKET:$bookingCode")
        binding.ivQrTicket.setImageBitmap(qrBitmap)
    }

    private fun setupListeners() {
        // Nút quay lại: BookingQR về Confirm
        binding.btnBack.setOnClickListener {
            finish()
        }

        // Nút nhập mã thủ công khi không hiện được QR
        binding.btnManualInput.setOnClickListener {
            val currentCode = binding.tvBookingCode.text.toString()
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.qr_manual_dialog_title))
                .setMessage(getString(R.string.qr_manual_dialog_message, currentCode))
                .setPositiveButton(getString(R.string.qr_manual_dialog_btn_close)) { dialog, _ ->
                    dialog.dismiss()
                }
                .show()
        }

        // Nút "Xem sơ đồ quán" -> Mở IndoorMapPreviewActivity (T19)
        binding.btnViewMap.setOnClickListener {
            val intent = android.content.Intent(this, IndoorMapPreviewActivity::class.java).apply {
                putExtra(IndoorMapPreviewActivity.EXTRA_BOOKING_ID, bookingId)
                putExtra(IndoorMapPreviewActivity.EXTRA_RESTAURANT_ID, restaurantId)
            }
            startActivity(intent)
        }

        // Nút "Tôi đã đến quán" -> Mở QRScanActivity (T19)
        binding.btnArrived.setOnClickListener {
            val intent = android.content.Intent(this, QRScanActivity::class.java).apply {
                putExtra(QRScanActivity.EXTRA_BOOKING_ID, bookingId)
                putExtra(QRScanActivity.EXTRA_RESTAURANT_ID, restaurantId)
            }
            startActivity(intent)
        }
    }

    private fun observeViewModel() {
        viewModel.booking.observe(this) { b ->
            if (b != null) {
                showBookingState()
                viewModel.loadBookingDetailExtras(b)
                renderStatus(b)

                val guestsStr = getString(R.string.booking_guest_format, b.guests)
                val summary = listOf(b.date, b.time, guestsStr).filter { it.isNotBlank() }.joinToString(" · ")
                binding.tvBookingDateTimeGuests.text = summary
                binding.tvDetailDateTime.text = listOf(b.date, b.time).filter { it.isNotBlank() }.joinToString(" · ")
                binding.tvDetailGuests.text = guestsStr
                binding.tvDetailDeposit.text = formatMoney(b.depositAmount)
                binding.tvDetailTable.text = getString(R.string.qr_detail_table_loading)
                binding.tvRoomTableLabel.text = getString(R.string.qr_detail_table_loading)

                val code = "BT${b.id}".take(12)
                binding.tvBookingCode.text = code

                val qrString = if (b.qrCode.isNotBlank()) b.qrCode else "BOOKTABLE_TICKET:$code"
                val qrBitmap = QrCodeGenerator.generateQrBitmap(qrString)
                binding.ivQrTicket.setImageBitmap(qrBitmap)
            } else if (
                hasStartedBookingLoad &&
                viewModel.isLoading.value != true &&
                viewModel.errorMessage.value.isNullOrBlank()
            ) {
                showEmptyState()
            }
        }

        viewModel.isLoading.observe(this) { loading ->
            if (loading) {
                showLoadingState()
            } else if (
                hasStartedBookingLoad &&
                viewModel.booking.value == null &&
                viewModel.errorMessage.value.isNullOrBlank()
            ) {
                showEmptyState()
            }
        }

        viewModel.bookingTable.observe(this) { table ->
            val booking = viewModel.booking.value ?: return@observe
            val tableLabel = when {
                table == null && booking.tableId.isBlank() -> getString(R.string.qr_detail_table_missing)
                table == null -> getString(R.string.qr_detail_table_table_format, booking.tableId)
                table.type == "room" -> getString(R.string.qr_detail_table_room_format, table.name, table.floor)
                else -> getString(R.string.qr_detail_table_table_format, table.name)
            }
            binding.tvDetailTable.text = tableLabel
            binding.tvRoomTableLabel.text = tableLabel
        }

        viewModel.orderItems.observe(this) { items ->
            if (items.isEmpty()) {
                binding.llPreOrderItems.visibility = View.GONE
            } else {
                binding.tvPreOrderItems.text = items.joinToString("\n") { item ->
                    getString(R.string.qr_detail_preorder_item_format, item.name, item.qty)
                }
                binding.llPreOrderItems.visibility = View.VISIBLE
            }
        }

        viewModel.restaurant.observe(this) { res ->
            if (res != null) {
                binding.tvRestaurantName.text = res.name
                binding.tvWelcomeBottom.text = getString(R.string.qr_restaurant_welcome_format, res.name)
            }
        }

        viewModel.errorMessage.observe(this) { err ->
            if (!err.isNullOrBlank()) {
                binding.llQrLoadingState.visibility = View.GONE
                if (viewModel.booking.value == null) {
                    binding.llQrEmptyState.visibility = View.GONE
                    hideBookingContent()
                }
                val message = when (err) {
                    PaymentViewModel.ERROR_QR_TABLE_LOAD -> getString(R.string.qr_detail_error_table)
                    PaymentViewModel.ERROR_QR_ORDER_ITEMS_LOAD -> getString(R.string.qr_detail_error_items)
                    else -> getString(R.string.qr_detail_error_generic)
                }
                SnackbarHelper.show(binding.root, message)
                viewModel.clearMessages()
            }
        }
    }

    private fun showLoadingState() {
        binding.llQrLoadingState.visibility = View.VISIBLE
        binding.llQrEmptyState.visibility = View.GONE
        hideBookingContent()
    }

    private fun showEmptyState() {
        binding.llQrLoadingState.visibility = View.GONE
        binding.llQrEmptyState.visibility = View.VISIBLE
        hideBookingContent()
    }

    private fun showBookingState() {
        binding.llQrLoadingState.visibility = View.GONE
        binding.llQrEmptyState.visibility = View.GONE
        setBookingContentVisible(true)
    }

    private fun hideBookingContent() {
        setBookingContentVisible(false)
        binding.llBottomActions.visibility = View.GONE
    }

    private fun setBookingContentVisible(visible: Boolean) {
        val visibility = if (visible) View.VISIBLE else View.GONE
        binding.tvQrIntroTitle.visibility = visibility
        binding.tvQrIntroSubtitle.visibility = visibility
        binding.llTicketCard.visibility = visibility
        if (!visible) {
            binding.tvQrTicketFooterNote.visibility = View.GONE
            binding.llBookingDetails.visibility = View.GONE
            binding.llPreOrderItems.visibility = View.GONE
        } else {
            binding.llBookingDetails.visibility = View.VISIBLE
        }
    }

    private fun renderStatus(b: Booking) {
        val status = BookingStatus.from(b.status)
        val statusTextId = when (status) {
            BookingStatus.PENDING -> R.string.history_status_pending
            BookingStatus.WAITING -> R.string.history_status_waiting
            BookingStatus.CONFIRMED -> R.string.history_status_confirmed
            BookingStatus.CHECKED_IN -> R.string.history_status_checked_in
            BookingStatus.SERVING -> R.string.history_status_serving
            BookingStatus.PAID -> R.string.history_status_paid
            BookingStatus.COMPLETED -> R.string.history_status_completed
            BookingStatus.REJECTED -> R.string.history_status_rejected
            BookingStatus.EXPIRED -> R.string.history_status_expired
            BookingStatus.CANCELLED -> R.string.history_status_cancelled
            BookingStatus.NO_SHOW -> R.string.history_status_no_show
        }
        binding.tvTicketStatus.setText(statusTextId)
        binding.tvDetailStatus.setText(statusTextId)

        val (statusBackgroundId, statusBackgroundColorId, statusColorId) = when (status) {
            BookingStatus.PENDING, BookingStatus.WAITING, BookingStatus.CONFIRMED ->
                Triple(
                    R.drawable.bg_history_status_confirmed,
                    R.color.history_status_confirmed_bg,
                    R.color.history_status_confirmed_text
                )
            BookingStatus.CHECKED_IN, BookingStatus.SERVING ->
                Triple(
                    R.drawable.bg_history_status_serving,
                    R.color.history_status_serving_bg,
                    R.color.history_status_serving_text
                )
            BookingStatus.PAID, BookingStatus.COMPLETED ->
                Triple(
                    R.drawable.bg_history_status_completed,
                    R.color.history_status_completed_bg,
                    R.color.history_status_completed_text
                )
            BookingStatus.CANCELLED, BookingStatus.REJECTED, BookingStatus.EXPIRED, BookingStatus.NO_SHOW ->
                Triple(
                    R.drawable.bg_history_status_cancelled,
                    R.color.history_status_cancelled_bg,
                    R.color.history_status_cancelled_text
                )
        }
        binding.tvTicketStatus.setBackgroundResource(statusBackgroundId)
        binding.tvTicketStatus.backgroundTintList = ContextCompat.getColorStateList(this, statusBackgroundColorId)
        binding.tvTicketStatus.setTextColor(ContextCompat.getColor(this, statusColorId))

        val canShowQr = status == BookingStatus.CONFIRMED || status == BookingStatus.CHECKED_IN
        binding.tvTitle.setText(if (canShowQr) R.string.qr_header_title else R.string.qr_detail_title)
        binding.tvBreadcrumb.setText(if (canShowQr) R.string.qr_breadcrumb else statusSubtitle(status))
        binding.tvQrIntroTitle.setText(if (canShowQr) R.string.qr_intro_title else R.string.qr_detail_intro_title)
        binding.tvQrIntroSubtitle.setText(if (canShowQr) R.string.qr_intro_subtitle else R.string.qr_detail_intro_subtitle)
        binding.tvQrIntroTitle.visibility = if (canShowQr) View.VISIBLE else View.GONE
        binding.tvQrIntroSubtitle.visibility = View.VISIBLE
        binding.ivQrTicket.visibility = if (canShowQr) View.VISIBLE else View.GONE
        binding.btnManualInput.visibility = if (canShowQr) View.VISIBLE else View.GONE
        binding.tvQrTicketFooterNote.visibility = if (canShowQr) View.VISIBLE else View.GONE

        when (status) {
            BookingStatus.PENDING, BookingStatus.WAITING -> {
                binding.btnArrived.visibility = View.GONE
                binding.btnViewMap.visibility = View.VISIBLE
            }
            BookingStatus.CONFIRMED -> {
                binding.btnArrived.visibility = View.VISIBLE
                binding.btnViewMap.visibility = View.VISIBLE
            }
            BookingStatus.CHECKED_IN, BookingStatus.SERVING -> {
                binding.btnArrived.visibility = View.GONE
                binding.btnViewMap.visibility = View.VISIBLE
            }
            else -> {
                binding.ivQrTicket.visibility = View.GONE
                binding.btnManualInput.visibility = View.GONE
                binding.btnArrived.visibility = View.GONE
                binding.btnViewMap.visibility = View.GONE
            }
        }

        val actionsVisible = status == BookingStatus.PENDING || status == BookingStatus.WAITING ||
            status == BookingStatus.CONFIRMED || status == BookingStatus.CHECKED_IN || status == BookingStatus.SERVING
        binding.llBottomActions.visibility = if (actionsVisible) View.VISIBLE else View.GONE
    }

    private fun statusSubtitle(status: BookingStatus): Int = when (status) {
        BookingStatus.PENDING -> R.string.qr_detail_subtitle_pending
        BookingStatus.WAITING -> R.string.qr_detail_subtitle_waiting
        BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN -> R.string.qr_breadcrumb
        BookingStatus.SERVING -> R.string.qr_detail_subtitle_serving
        BookingStatus.PAID -> R.string.qr_detail_subtitle_paid
        BookingStatus.COMPLETED -> R.string.qr_detail_subtitle_completed
        BookingStatus.REJECTED -> R.string.qr_detail_subtitle_rejected
        BookingStatus.EXPIRED -> R.string.qr_detail_subtitle_expired
        BookingStatus.CANCELLED -> R.string.qr_detail_subtitle_cancelled
        BookingStatus.NO_SHOW -> R.string.qr_detail_subtitle_no_show
    }

    companion object {
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
        const val ROLE_CUSTOMER = "customer"
        const val ROLE_OWNER = "owner"
    }
}
