package com.ute.quanlydatban.ui.owner

import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.button.MaterialButton
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.databinding.ActivityOwnerBookingDetailBinding
import com.ute.quanlydatban.databinding.ItemConfirmDishBinding
import com.ute.quanlydatban.util.AppDialog
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.util.formatMoney
import com.ute.quanlydatban.util.isBookingOverdue
import com.ute.quanlydatban.viewmodel.BookingWithDetails
import com.ute.quanlydatban.viewmodel.OwnerBookingViewModel

class OwnerBookingDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOwnerBookingDetailBinding

    private val viewModel by lazy {
        ViewModelProvider(this, OwnerBookingViewModel.Factory())[OwnerBookingViewModel::class.java]
    }

    private var bookingId: String = ""
    private var currentStatus: BookingStatus = BookingStatus.PENDING

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityOwnerBookingDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        if (bookingId.isBlank()) {
            SnackbarHelper.show(binding.root, "Không tìm thấy mã đơn đặt bàn.")
            finish()
            return
        }

        setupTopBar()
        setupListeners()
        observeViewModel()
    }

    override fun onStart() {
        super.onStart()
        if (bookingId.isNotBlank()) {
            viewModel.startListeningBooking(bookingId)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopListeningBooking()
    }

    private fun setupTopBar() {
        // Nút quay lại: Detail về List
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnMoreOptions.setOnClickListener {
            SnackbarHelper.show(binding.root, getString(R.string.feature_coming_soon))
        }
    }

    private fun setupListeners() {
        binding.llPreOrderHeading.setOnClickListener {
            openPreOrderScreen()
        }

        binding.llPreOrderCard.setOnClickListener {
            openPreOrderScreen()
        }

        binding.btnStatusWaiting.setOnClickListener {
            onStatusOptionClicked(BookingStatus.WAITING)
        }
        binding.btnStatusConfirmed.setOnClickListener {
            onStatusOptionClicked(BookingStatus.CONFIRMED)
        }
        binding.btnStatusCheckedIn.setOnClickListener {
            onStatusOptionClicked(BookingStatus.CHECKED_IN)
        }
        binding.btnStatusCancelled.setOnClickListener {
            onStatusOptionClicked(BookingStatus.CANCELLED)
        }
    }

    private fun onStatusOptionClicked(targetStatus: BookingStatus) {
        if (targetStatus == BookingStatus.CANCELLED && currentStatus.canTransitionTo(BookingStatus.CANCELLED)) {
            AppDialog.confirm(
                context = this,
                title = getString(R.string.owner_booking_cancel_dialog_title),
                message = getString(R.string.owner_booking_cancel_dialog_message),
                positiveText = getString(R.string.owner_booking_cancel_dialog_btn_confirm),
                negativeText = getString(R.string.owner_booking_reject_dialog_btn_cancel),
                destructive = true,
                onPositive = {
                    viewModel.updateBookingStatus(bookingId, BookingStatus.CANCELLED)
                }
            )
            return
        }
        viewModel.updateBookingStatus(bookingId, targetStatus)
    }

    private fun openPreOrderScreen() {
        if (bookingId.isBlank()) {
            SnackbarHelper.show(binding.root, "Không tìm thấy mã đơn đặt bàn.")
            return
        }

        val detail = viewModel.currentBookingDetail.value
        if (detail != null && detail.preOrderItems.isEmpty()) {
            SnackbarHelper.show(binding.root, getString(R.string.owner_booking_preorder_empty))
            return
        }

        val intent = Intent(this, OwnerPreOrderActivity::class.java).apply {
            putExtra(OwnerPreOrderActivity.EXTRA_BOOKING_ID, bookingId)
        }
        startActivity(intent)
    }

    private fun showRejectConfirmDialog() {
        AppDialog.confirm(
            context = this,
            title = getString(R.string.owner_booking_reject_dialog_title),
            message = getString(R.string.owner_booking_reject_dialog_message),
            positiveText = getString(R.string.owner_booking_reject_dialog_btn_confirm),
            negativeText = getString(R.string.owner_booking_reject_dialog_btn_cancel),
            destructive = true,
            onPositive = {
                viewModel.rejectBooking(bookingId) { success ->
                    if (success) {
                        SnackbarHelper.show(binding.root, getString(R.string.owner_booking_reject_success))
                    }
                }
            }
        )
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(this) { loading ->
            if (loading) {
                UiStateHelper.showLoading(binding.layoutStates.root)
            } else {
                UiStateHelper.hideAll(binding.layoutStates.root)
            }
        }

        viewModel.currentBookingDetail.observe(this) { detail ->
            if (detail != null) {
                populateData(detail)
            }
        }

        viewModel.isUpdatingStatus.observe(this) { updating ->
            binding.btnStatusWaiting.isEnabled = !updating
            binding.btnStatusConfirmed.isEnabled = !updating
            binding.btnStatusCheckedIn.isEnabled = !updating
            binding.btnStatusCancelled.isEnabled = !updating
            binding.btnReject.isEnabled = !updating
            if (updating) {
                binding.btnConfirm.isEnabled = false
            } else {
                viewModel.currentBookingDetail.value?.let { renderStatus(it) }
            }
        }

        viewModel.statusUpdateSuccess.observe(this) { newStatus ->
            if (newStatus != null) {
                SnackbarHelper.show(
                    binding.root,
                    getString(R.string.owner_booking_status_update_success, getStatusLabel(newStatus))
                )
                viewModel.clearMessages()
            }
        }

        viewModel.errorMessage.observe(this) { err ->
            if (!err.isNullOrBlank()) {
                SnackbarHelper.show(binding.root, resolveErrorMessage(err))
                viewModel.clearMessages()
            }
        }

        viewModel.actionSuccessMessage.observe(this) { msg ->
            if (msg != null) {
                SnackbarHelper.show(binding.root, msg)
                viewModel.clearMessages()
            }
        }
    }

    private fun populateData(detail: BookingWithDetails) {
        val booking = detail.booking

        binding.tvBookingCode.text = "#BT-${booking.id.takeLast(4)}"

        // Trạng thái & Nút hành động
        renderStatus(detail)

        // Khách hàng
        val name = detail.customerName.ifBlank { "Khách hàng" }
        binding.tvCustomerName.text = name
        val words = name.trim().split("\\s+".toRegex())
        binding.tvCustomerAvatar.text = if (words.size >= 2) {
            "${words.first().take(1)}${words.last().take(1)}".uppercase()
        } else {
            name.take(2).uppercase()
        }
        binding.tvCustomerPhoneType.text = "${detail.customerPhone.ifBlank { "090 123 4567" }} · ${getString(R.string.owner_booking_customer_regular)}"

        // Gọi điện cho khách
        binding.btnCallCustomer.setOnClickListener {
            if (detail.customerPhone.isNotBlank()) {
                val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${detail.customerPhone}"))
                startActivity(dialIntent)
            }
        }

        // Tiền cọc
        val deposit = booking.depositAmount.takeIf { it > 0 } ?: 100_000L
        binding.tvDepositAmount.text = getString(R.string.owner_booking_deposit_paid_format, formatMoney(deposit))

        // Thời gian & bàn
        binding.tvArrivalTime.text = "${booking.time.ifBlank { "18:30" }} · ${booking.date.ifBlank { "Hôm nay" }}"
        binding.tvArrivalDate.text = booking.date.ifBlank { "Hôm nay" }
        binding.tvTableAndGuests.text = "${detail.tableName.ifBlank { "Bàn chung" }} · ${booking.guests} khách"
        binding.tvRoomType.text = detail.roomType

        // Danh sách món đặt trước
        val dishes = detail.preOrderItems
        val container = binding.llDishesContainer
        container.removeAllViews()

        if (dishes.isEmpty()) {
            binding.tvPreOrderCount.text = "0 món"
            binding.tvPreOrderEmpty.visibility = View.VISIBLE
            binding.vPreOrderDivider.visibility = View.GONE
            binding.llSubtotalRow.visibility = View.GONE
        } else {
            binding.tvPreOrderCount.text = getString(R.string.owner_booking_preorder_count_format, dishes.size)
            binding.tvPreOrderEmpty.visibility = View.GONE
            binding.vPreOrderDivider.visibility = View.VISIBLE
            binding.llSubtotalRow.visibility = View.VISIBLE

            var subtotal = 0L
            for (dish in dishes) {
                val itemBinding = ItemConfirmDishBinding.inflate(LayoutInflater.from(this), container, false)
                itemBinding.tvDishNameQty.text = "${dish.qty}×  ${dish.name}"
                val orderer = dish.userName.ifBlank {
                    if (dish.userId.isBlank() || dish.userId == booking.userId) {
                        getString(R.string.invite_host_label)
                    } else {
                        getString(R.string.invite_guest_fallback)
                    }
                }
                itemBinding.tvDishOrderedBy.text = getString(R.string.owner_preorder_ordered_by_format, orderer)
                itemBinding.tvDishOrderedBy.visibility = View.VISIBLE
                val price = dish.qty * dish.unitPrice
                subtotal += price
                itemBinding.tvDishTotalPrice.text = formatMoney(price)
                container.addView(itemBinding.root)
            }
            binding.tvPreOrderSubtotal.text = formatMoney(subtotal)
        }
    }

    private fun resolveErrorMessage(err: String): String {
        val conflictPrefix = "${BookingRepository.ERROR_BOOKING_STATUS_CONFLICT}:"
        if (err.startsWith(conflictPrefix)) {
            val parts = err.removePrefix(conflictPrefix).split(":")
            if (parts.size == 2) {
                val from = BookingStatus.from(parts[0])
                val to = BookingStatus.from(parts[1])
                if (from == to) {
                    return getString(R.string.owner_booking_status_same_error, getStatusLabel(from))
                }
                if (from == BookingStatus.CANCELLED ||
                    from == BookingStatus.REJECTED ||
                    from == BookingStatus.EXPIRED ||
                    from == BookingStatus.NO_SHOW ||
                    from == BookingStatus.COMPLETED
                ) {
                    return getString(R.string.owner_booking_status_terminal_error, getStatusLabel(from))
                }
                if ((from == BookingStatus.WAITING || from == BookingStatus.PENDING) &&
                    to == BookingStatus.CHECKED_IN
                ) {
                    return getString(R.string.owner_booking_status_skip_checkin_error)
                }
                return getString(
                    R.string.owner_booking_status_invalid_transition_error,
                    getStatusLabel(from),
                    getStatusLabel(to)
                )
            }
            return getString(R.string.booking_error_status_conflict)
        }
        return when {
            err == BookingRepository.ERROR_BOOKING_STATUS_CONFLICT ->
                getString(R.string.booking_error_status_conflict)
            err == BookingRepository.ERROR_BOOKING_PAST_SCHEDULE ->
                getString(R.string.owner_booking_error_past_time)
            err == BookingRepository.ERROR_BOOKING_NOT_FOUND ->
                getString(R.string.owner_booking_status_not_found_error)
            err == BookingRepository.ERROR_VOUCHER_RELEASE_FAILED ->
                getString(R.string.booking_error_voucher_release)
            err == BookingRepository.ERROR_BOOKING_RESOURCE_RELEASE_FAILED ->
                getString(R.string.booking_error_resource_release)
            err == BookingRepository.ERROR_BOOKING_OPERATION_FAILED || err.matches(Regex("[A-Z0-9_:]+")) ->
                getString(R.string.owner_booking_status_network_error)
            else -> err
        }
    }

    private fun getStatusLabel(status: BookingStatus): String = when (status) {
        BookingStatus.PENDING, BookingStatus.WAITING -> getString(R.string.booking_status_waiting)
        BookingStatus.CONFIRMED -> getString(R.string.booking_status_confirmed)
        BookingStatus.CHECKED_IN -> getString(R.string.booking_status_checked_in)
        BookingStatus.CANCELLED -> getString(R.string.booking_status_cancelled)
        BookingStatus.SERVING -> getString(R.string.booking_status_serving)
        BookingStatus.PAID -> getString(R.string.booking_status_paid)
        BookingStatus.COMPLETED -> getString(R.string.booking_status_completed)
        BookingStatus.REJECTED -> getString(R.string.booking_status_rejected)
        BookingStatus.EXPIRED -> getString(R.string.booking_status_expired)
        BookingStatus.NO_SHOW -> getString(R.string.booking_status_no_show)
    }

    private fun styleStatusButton(
        button: MaterialButton,
        targetStatus: BookingStatus,
        activeColorRes: Int
    ) {
        val isSelected = currentStatus == targetStatus
        val canTransition = currentStatus.canTransitionTo(targetStatus)
        val strokeWidthPx = resources.getDimensionPixelSize(R.dimen.owner_status_btn_stroke_width)

        when {
            isSelected -> {
                button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, activeColorRes))
                button.setTextColor(ContextCompat.getColor(this, R.color.white))
                button.strokeWidth = 0
            }
            canTransition -> {
                val borderColor = if (targetStatus == BookingStatus.CANCELLED) {
                    R.color.booktable_error
                } else {
                    R.color.booktable_orange
                }
                val textColor = if (targetStatus == BookingStatus.CANCELLED) {
                    R.color.booktable_error
                } else {
                    R.color.booktable_dark
                }
                button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.white))
                button.setTextColor(ContextCompat.getColor(this, textColor))
                button.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(this, borderColor))
                button.strokeWidth = strokeWidthPx
            }
            else -> {
                button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.voucher_disabled_bg))
                button.setTextColor(ContextCompat.getColor(this, R.color.booktable_muted))
                button.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.payment_card_border))
                button.strokeWidth = strokeWidthPx
            }
        }
    }

    private fun renderStatus(detail: BookingWithDetails) {
        val booking = detail.booking
        val status = BookingStatus.from(booking.status)
        currentStatus = status

        binding.tvStatusText.text = getStatusLabel(status)
        val badgeColorRes = when (status) {
            BookingStatus.PENDING, BookingStatus.WAITING -> R.color.owner_stat_waiting
            BookingStatus.CONFIRMED -> R.color.booktable_orange
            BookingStatus.CHECKED_IN, BookingStatus.SERVING, BookingStatus.PAID, BookingStatus.COMPLETED -> R.color.booking_success_green
            BookingStatus.CANCELLED, BookingStatus.REJECTED, BookingStatus.EXPIRED, BookingStatus.NO_SHOW -> R.color.booktable_error
        }
        val badgeColor = ContextCompat.getColor(this, badgeColorRes)
        binding.tvStatusText.setTextColor(badgeColor)
        binding.vStatusMarker.backgroundTintList = ColorStateList.valueOf(badgeColor)

        styleStatusButton(binding.btnStatusWaiting, BookingStatus.WAITING, R.color.owner_stat_waiting)
        styleStatusButton(binding.btnStatusConfirmed, BookingStatus.CONFIRMED, R.color.booktable_orange)
        styleStatusButton(binding.btnStatusCheckedIn, BookingStatus.CHECKED_IN, R.color.booking_success_green)
        styleStatusButton(binding.btnStatusCancelled, BookingStatus.CANCELLED, R.color.booktable_error)

        when (status) {
            BookingStatus.PENDING, BookingStatus.WAITING -> {
                val isOverdue = isBookingOverdue(booking)
                binding.llBottomActions.visibility = View.VISIBLE
                binding.btnReject.visibility = View.VISIBLE
                binding.btnConfirm.visibility = if (isOverdue) View.GONE else View.VISIBLE
                binding.btnConfirm.isEnabled = !isOverdue && viewModel.isUpdatingStatus.value != true
                binding.btnConfirm.text = getString(R.string.owner_booking_btn_confirm)
                binding.btnConfirm.setOnClickListener {
                    viewModel.updateBookingStatus(bookingId, BookingStatus.CONFIRMED)
                }
                binding.btnReject.setOnClickListener {
                    showRejectConfirmDialog()
                }
            }
            BookingStatus.CONFIRMED -> {
                binding.llBottomActions.visibility = View.VISIBLE
                binding.btnReject.visibility = View.GONE
                binding.btnConfirm.visibility = View.VISIBLE
                binding.btnConfirm.isEnabled = true
                binding.btnConfirm.text = "Quét vé / Check-in"
                binding.btnConfirm.setOnClickListener {
                    val intent = Intent(this, com.ute.quanlydatban.ui.owner.scan.OwnerQRScanActivity::class.java)
                    startActivity(intent)
                }
            }
            BookingStatus.CHECKED_IN -> {
                binding.llBottomActions.visibility = View.VISIBLE
                binding.btnReject.visibility = View.GONE
                binding.btnConfirm.visibility = View.VISIBLE
                binding.btnConfirm.isEnabled = true
                binding.btnConfirm.text = "Quét vé bắt đầu phục vụ"
                binding.btnConfirm.setOnClickListener {
                    val intent = Intent(this, com.ute.quanlydatban.ui.owner.scan.OwnerQRScanActivity::class.java)
                    startActivity(intent)
                }
            }
            BookingStatus.SERVING -> {
                binding.llBottomActions.visibility = View.VISIBLE
                binding.btnReject.visibility = View.GONE
                binding.btnConfirm.visibility = View.VISIBLE
                binding.btnConfirm.isEnabled = true
                binding.btnConfirm.text = "Thanh toán (Checkout)"
                binding.btnConfirm.setOnClickListener {
                    val intent = Intent(this, com.ute.quanlydatban.ui.owner.checkout.OwnerCheckoutActivity::class.java).apply {
                        putExtra(com.ute.quanlydatban.ui.owner.checkout.OwnerCheckoutActivity.EXTRA_BOOKING_ID, bookingId)
                    }
                    startActivity(intent)
                }
            }
            else -> {
                binding.llBottomActions.visibility = View.GONE
            }
        }
    }

    companion object {
        const val EXTRA_BOOKING_ID = "extra_booking_id"
    }
}
