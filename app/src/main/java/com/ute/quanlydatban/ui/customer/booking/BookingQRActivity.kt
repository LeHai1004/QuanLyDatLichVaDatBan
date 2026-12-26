package com.ute.quanlydatban.ui.customer.booking

import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.ute.quanlydatban.ui.customer.invite.InviteFriendsActivity
import androidx.lifecycle.ViewModelProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.databinding.ActivityBookingQrBinding
import com.ute.quanlydatban.databinding.ItemBookingPreorderBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.calculateOrderPriceBreakdown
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
        binding.ivQrTicket.setImageBitmap(generateQrBitmap(bookingId))
    }

    private fun setupListeners() {
        // Nút quay lại: BookingQR về Confirm
        binding.btnBack.setOnClickListener {
            finish()
        }

        // Nút nhập mã thủ công khi không hiện được QR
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

        binding.btnTicketBack.setOnClickListener { finish() }
        binding.btnInviteFriends.setOnClickListener {
            val booking = viewModel.booking.value ?: return@setOnClickListener
            startActivity(InviteFriendsActivity.newIntent(this, booking.id, booking.restaurantId))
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
                val tableLabel = if (b.tableId.isBlank()) {
                    getString(R.string.ticket_table_unknown)
                } else {
                    getString(R.string.qr_detail_table_loading)
                }
                binding.tvDetailTable.text = tableLabel
                binding.tvRoomTableLabel.text = tableLabel

                val code = "BT${b.id}".take(12)
                binding.tvBookingCode.text = code

                val qrContent = b.qrCode.ifBlank { b.id }
                binding.ivQrTicket.setImageBitmap(generateQrBitmap(qrContent))
                renderPreOrderPriceBreakdown()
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
                table == null -> getString(R.string.ticket_table_unknown)
                table.floor > 0 -> getString(R.string.ticket_table_floor_format, table.name, table.floor)
                else -> table.name
            }
            binding.tvDetailTable.text = tableLabel
            binding.tvRoomTableLabel.text = tableLabel
        }

        viewModel.orderItems.observe(this) { items ->
            val rows = binding.llPreOrderRows
            rows.removeAllViews()
            if (items.isEmpty()) {
                binding.llPreOrderItems.visibility = View.GONE
            } else {
                items.forEachIndexed { index, item ->
                    val rowBinding = ItemBookingPreorderBinding.inflate(layoutInflater, rows, false)
                    rowBinding.tvItemName.text = getString(
                        R.string.ticket_order_item_format,
                        item.qty,
                        item.name
                    )
                    rowBinding.tvItemQty.text = getString(
                        R.string.ticket_order_unit_price_format,
                        formatMoney(item.unitPrice)
                    )
                    rowBinding.tvItemTotal.text = formatMoney(item.unitPrice * item.qty.toLong())
                    rowBinding.vItemDivider.visibility = if (index == items.lastIndex) View.GONE else View.VISIBLE
                    rows.addView(rowBinding.root)
                }
                binding.tvPreOrderCount.text = getString(
                    R.string.ticket_order_count_format,
                    items.sumOf { it.qty.toLong() }
                )
                binding.tvPreOrderSubtotalLabel.text = getString(
                    R.string.cart_subtotal_format,
                    items.sumOf { it.qty.toLong() }
                )
                binding.llPreOrderItems.visibility = View.VISIBLE
            }
            renderPreOrderPriceBreakdown()
        }

        viewModel.restaurant.observe(this) { res ->
            if (res != null) {
                binding.tvRestaurantName.text = res.name
                binding.tvWelcomeBottom.text = getString(R.string.qr_restaurant_welcome_format, res.name)
            }
        }

        viewModel.errorMessage.observe(this) { err ->
            if (!err.isNullOrBlank()) {
                if (viewModel.booking.value == null) {
                    showEmptyState()
                } else {
                    binding.llQrLoadingState.visibility = View.GONE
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
            BookingStatus.PENDING -> R.string.ticket_status_pending
            BookingStatus.WAITING -> R.string.ticket_status_waiting
            BookingStatus.CONFIRMED -> R.string.ticket_status_confirmed
            BookingStatus.CHECKED_IN -> R.string.history_status_checked_in
            BookingStatus.SERVING -> R.string.history_status_serving
            BookingStatus.PAID -> R.string.history_status_paid
            BookingStatus.COMPLETED -> R.string.history_status_completed
            BookingStatus.REJECTED -> R.string.ticket_status_rejected
            BookingStatus.EXPIRED -> R.string.ticket_status_expired
            BookingStatus.CANCELLED -> R.string.ticket_status_cancelled
            BookingStatus.NO_SHOW -> R.string.history_status_no_show
        }

        binding.tvTicketStatus.setText(statusTextId)
        binding.tvDetailStatus.setText(statusTextId)

        val (statusBackgroundColorId, statusColorId) = when (status) {
            BookingStatus.WAITING -> R.color.ticket_status_waiting_bg to R.color.ticket_status_waiting_text
            BookingStatus.CONFIRMED -> R.color.ticket_status_confirmed_bg to R.color.ticket_status_confirmed_text
            BookingStatus.PENDING -> R.color.ticket_status_pending_bg to R.color.ticket_status_pending_text
            BookingStatus.EXPIRED, BookingStatus.CANCELLED, BookingStatus.NO_SHOW ->
                R.color.ticket_status_expired_bg to R.color.ticket_status_expired_text
            BookingStatus.REJECTED -> R.color.ticket_status_rejected_bg to R.color.ticket_status_rejected_text
            BookingStatus.CHECKED_IN, BookingStatus.SERVING ->
                R.color.history_status_serving_bg to R.color.history_status_serving_text
            BookingStatus.PAID, BookingStatus.COMPLETED ->
                R.color.history_status_completed_bg to R.color.history_status_completed_text
        }
        binding.tvTicketStatus.backgroundTintList = ContextCompat.getColorStateList(this, statusBackgroundColorId)
        binding.tvTicketStatus.setTextColor(ContextCompat.getColor(this, statusColorId))
        binding.tvDetailStatus.backgroundTintList = ContextCompat.getColorStateList(this, statusBackgroundColorId)
        binding.tvDetailStatus.setTextColor(ContextCompat.getColor(this, statusColorId))

        val isWaiting = status == BookingStatus.WAITING
        val canShowQr = isWaiting || status == BookingStatus.CONFIRMED ||
            status == BookingStatus.CHECKED_IN || status == BookingStatus.SERVING ||
            status == BookingStatus.PAID || status == BookingStatus.COMPLETED
        binding.tvTitle.setText(if (canShowQr) R.string.qr_header_title else R.string.qr_detail_title)
        binding.tvBreadcrumb.setText(if (canShowQr) R.string.qr_breadcrumb else statusSubtitle(status))
        binding.tvQrIntroTitle.setText(if (canShowQr) R.string.qr_intro_title else R.string.qr_detail_intro_title)
        binding.tvQrIntroSubtitle.setText(if (canShowQr) R.string.qr_intro_subtitle else R.string.qr_detail_intro_subtitle)
        binding.tvQrIntroTitle.visibility = if (canShowQr) View.VISIBLE else View.GONE
        binding.tvQrIntroSubtitle.visibility = View.VISIBLE
        binding.flQrPreview.visibility = if (canShowQr) View.VISIBLE else View.GONE
        binding.ivQrTicket.visibility = if (canShowQr) View.VISIBLE else View.GONE
        // Giữ mã QR rõ để khách có thể đọc lại; trạng thái chờ được thể hiện bằng nhãn riêng.
        binding.ivQrTicket.alpha = 1f
        binding.tvQrWaitingHint.visibility = if (isWaiting) View.VISIBLE else View.GONE
        binding.tvQrTicketFooterNote.visibility = if (canShowQr) View.VISIBLE else View.GONE

        val statusMessage = when (status) {
            BookingStatus.EXPIRED -> R.string.ticket_expired_title to R.string.ticket_expired_message
            BookingStatus.CANCELLED -> R.string.ticket_cancelled_title to R.string.ticket_cancelled_message
            BookingStatus.REJECTED -> R.string.ticket_rejected_title to R.string.ticket_rejected_message
            BookingStatus.PENDING -> R.string.ticket_pending_title to R.string.ticket_pending_message
            else -> null
        }
        binding.llTicketStatusState.visibility = if (statusMessage == null) View.GONE else View.VISIBLE
        statusMessage?.let { (titleId, messageId) ->
            binding.tvTicketStatusTitle.setText(titleId)
            binding.tvTicketStatusMessage.setText(messageId)
            val iconId = if (status == BookingStatus.CANCELLED || status == BookingStatus.REJECTED) {
                R.drawable.ic_notification_cancel
            } else {
                R.drawable.ic_clock
            }
            val iconColorId = if (status == BookingStatus.REJECTED) {
                R.color.ticket_status_rejected_text
            } else {
                R.color.ticket_status_expired_text
            }
            binding.ivTicketStatusIcon.setImageResource(iconId)
            binding.ivTicketStatusIcon.backgroundTintList =
                ContextCompat.getColorStateList(this, R.color.ticket_status_icon_bg)
            binding.ivTicketStatusIcon.imageTintList = ContextCompat.getColorStateList(this, iconColorId)
        }

        val grayCode = status == BookingStatus.PENDING || status == BookingStatus.EXPIRED ||
            status == BookingStatus.CANCELLED || status == BookingStatus.REJECTED
        binding.tvBookingCode.setTextColor(
            ContextCompat.getColor(this, if (grayCode) R.color.ticket_status_expired_text else R.color.booktable_dark)
        )

        when (status) {
            BookingStatus.WAITING, BookingStatus.CONFIRMED, BookingStatus.CHECKED_IN, BookingStatus.SERVING ->
                binding.btnViewMap.visibility = View.VISIBLE
            else -> binding.btnViewMap.visibility = View.GONE
        }
        binding.btnArrived.visibility = if (status == BookingStatus.CONFIRMED) View.VISIBLE else View.GONE
        val isInviteEligible = status in setOf(
            BookingStatus.WAITING,
            BookingStatus.CONFIRMED,
            BookingStatus.CHECKED_IN,
            BookingStatus.SERVING
        ) && b.userId == FirebaseAuth.getInstance().currentUser?.uid
        binding.btnInviteFriends.visibility = if (isInviteEligible) View.VISIBLE else View.GONE

        val activeStatus = status == BookingStatus.WAITING || status == BookingStatus.CONFIRMED ||
            status == BookingStatus.CHECKED_IN || status == BookingStatus.SERVING
        binding.btnTicketBack.visibility = if (activeStatus) View.GONE else View.VISIBLE
        binding.llBottomActions.visibility = View.VISIBLE
    }

    private fun renderPreOrderPriceBreakdown() {
        val booking = viewModel.booking.value ?: return
        val items = viewModel.orderItems.value.orEmpty()
        if (items.isEmpty()) return

        val subtotal = items.sumOf { it.unitPrice * it.qty }
        val deposit = booking.depositAmount.takeIf { it > 0L } ?: 100_000L
        val breakdown = calculateOrderPriceBreakdown(
            subtotal = subtotal,
            voucherDiscount = booking.voucherDiscountAmount,
            deposit = deposit
        )
        binding.tvPreOrderItems.text = formatMoney(breakdown.subtotal)
        if (breakdown.voucherDiscount > 0L) {
            binding.llPreOrderVoucherDiscountRow.visibility = View.VISIBLE
            binding.tvPreOrderVoucherDiscount.text = "−${formatMoney(breakdown.voucherDiscount)}"
        } else {
            binding.llPreOrderVoucherDiscountRow.visibility = View.GONE
        }
        binding.tvPreOrderDepositApplied.text = formatMoney(breakdown.depositApplied)
        if (breakdown.depositExcess > 0L) {
            binding.llPreOrderDepositExcessRow.visibility = View.VISIBLE
            binding.tvPreOrderDepositExcess.text = formatMoney(breakdown.depositExcess)
        } else {
            binding.llPreOrderDepositExcessRow.visibility = View.GONE
        }
        binding.tvPreOrderRemaining.text = formatMoney(breakdown.remaining)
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
        private const val QR_BITMAP_SIZE = 512
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
        const val ROLE_CUSTOMER = "customer"
        const val ROLE_OWNER = "owner"
    }

    private fun generateQrBitmap(content: String): Bitmap? = runCatching {
        val matrix = QRCodeWriter().encode(
            content,
            BarcodeFormat.QR_CODE,
            QR_BITMAP_SIZE,
            QR_BITMAP_SIZE,
            mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
            )
        )
        val foreground = ContextCompat.getColor(this, R.color.booktable_dark)
        val background = ContextCompat.getColor(this, R.color.payment_qr_code_bg)
        Bitmap.createBitmap(QR_BITMAP_SIZE, QR_BITMAP_SIZE, Bitmap.Config.ARGB_8888).also { bitmap ->
            for (x in 0 until QR_BITMAP_SIZE) {
                for (y in 0 until QR_BITMAP_SIZE) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) foreground else background)
                }
            }
        }
    }.onFailure {
        SnackbarHelper.show(binding.root, getString(R.string.qr_detail_error_generic))
    }.getOrNull()
}
