package com.ute.quanlydatban.ui.customer.history

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.snackbar.Snackbar
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.databinding.ActivityBookingChangeBinding
import com.ute.quanlydatban.util.AppDialog
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.BookingChangeViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class BookingChangeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_SHOW_CANCEL_DIRECT = "extra_show_cancel_direct"
    }

    private lateinit var binding: ActivityBookingChangeBinding
    private val viewModel: BookingChangeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBookingChangeBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        if (bookingId.isBlank()) {
            AppDialog.error(this, message = getString(R.string.booking_change_missing_id)) {
                finish()
            }
            return
        }

        setupListeners()
        observeViewModel()

        viewModel.loadBooking(bookingId)

        if (intent.getBooleanExtra(EXTRA_SHOW_CANCEL_DIRECT, false)) {
            showCancelConfirmationDialog()
        }
    }

    private fun setupListeners() {
        binding.ivBack.setOnClickListener { finish() }

        binding.llSelectDate.setOnClickListener { showDatePicker() }
        binding.llSelectTime.setOnClickListener { showTimePicker() }
        binding.llSelectTable.setOnClickListener { showTablePicker() }

        binding.btnConfirmChange.setOnClickListener {
            viewModel.submitReschedule()
        }

        binding.btnCancelBooking.setOnClickListener {
            showCancelConfirmationDialog()
        }
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(this) { loading ->
            binding.flLoadingOverlay.visibility = if (loading) View.VISIBLE else View.GONE
            binding.btnConfirmChange.isEnabled = !loading
            binding.btnCancelBooking.isEnabled = !loading
        }

        viewModel.errorMessage.observe(this) { error ->
            if (!error.isNullOrBlank()) {
                if (error in setOf(
                        BookingRepository.ERROR_BOOKING_RESOURCE_RELEASE_FAILED,
                        BookingRepository.ERROR_VOUCHER_RELEASE_FAILED,
                        BookingRepository.ERROR_BOOKING_REFUND_FAILED
                    )
                ) {
                    Snackbar.make(binding.root, bookingErrorMessage(error), Snackbar.LENGTH_SHORT)
                        .addCallback(object : Snackbar.Callback() {
                            override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                                if (!isFinishing) finish()
                            }
                        })
                        .show()
                } else {
                    SnackbarHelper.show(binding.root, bookingErrorMessage(error))
                }
            }
        }

        viewModel.booking.observe(this) { booking ->
            if (booking != null) {
                binding.tvCurrentBookingId.text = getString(R.string.booking_change_label_booking_id, booking.id)
                binding.tvCurrentDateTime.text = getString(
                    R.string.booking_change_label_current_time,
                    booking.date,
                    booking.time
                )
                binding.tvCurrentTable.visibility = View.GONE
                binding.tvCurrentGuests.text = getString(
                    R.string.booking_change_label_guests,
                    booking.guests
                )
            }
        }

        viewModel.currentTable.observe(this) { table ->
            if (table == null || table.name.isBlank()) {
                binding.tvCurrentTable.visibility = View.GONE
            } else {
                val prefix = if (table.type.equals("room", ignoreCase = true)) {
                    R.string.invite_room_prefix
                } else {
                    R.string.invite_table_prefix
                }
                val format = if (table.type.equals("room", ignoreCase = true)) {
                    R.string.invite_room_name_format
                } else {
                    R.string.invite_table_name_format
                }
                val locationName = getString(
                    format,
                    table.name.removePrefix(getString(prefix)).trimStart()
                )
                val location = getString(R.string.invite_booking_location_format, locationName, table.floor)
                binding.tvCurrentTable.text = getString(R.string.booking_change_label_current_table, location)
                binding.tvCurrentTable.visibility = View.VISIBLE
            }
        }

        viewModel.restaurant.observe(this) { res ->
            if (res != null) {
                binding.tvCurrentRestaurantName.text = res.name
            }
        }

        viewModel.selectedDate.observe(this) { date ->
            binding.tvNewDate.text = date
        }

        viewModel.selectedTime.observe(this) { time ->
            binding.tvNewTime.text = time
        }

        viewModel.selectedTable.observe(this) { table ->
            if (table != null) {
                binding.tvNewTable.text = "${table.name} (Tầng ${table.floor} - ${table.capacity} chỗ)"
            } else {
                binding.tvNewTable.text = getString(R.string.booking_change_label_new_table)
            }
        }

        viewModel.changeSuccess.observe(this) { success ->
            if (success) {
                AppDialog.success(this, message = getString(R.string.booking_change_success)) {
                    finish()
                }
            }
        }

        viewModel.cancelSuccess.observe(this) { success ->
            if (success) {
                Snackbar.make(
                    binding.root,
                    getString(R.string.booking_cancel_success),
                    Snackbar.LENGTH_SHORT
                ).addCallback(object : Snackbar.Callback() {
                    override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                        if (!isFinishing) finish()
                    }
                }).show()
            }
        }
    }

    private fun bookingErrorMessage(error: String): String {
        val resourceId = when {
            error == BookingRepository.ERROR_INVALID_SCHEDULE ->
                R.string.booking_error_invalid_schedule
            error == BookingRepository.ERROR_TABLES_LOAD_FAILED ->
                R.string.booking_error_tables_load
            error == BookingRepository.ERROR_SLOT_CONFLICT ->
                R.string.booking_change_error_conflict
            error == BookingRepository.ERROR_BOOKING_CANCEL_NOT_ALLOWED ->
                R.string.booking_error_cancel_not_allowed
            error == BookingRepository.ERROR_BOOKING_CANNOT_MODIFY ->
                R.string.history_cannot_modify_checked_in
            error == BookingRepository.ERROR_BOOKING_PAST_SCHEDULE ->
                R.string.booking_error_past_time
            error == BookingRepository.ERROR_BOOKING_ALREADY_FINISHED ->
                R.string.booking_error_already_finished
            error == BookingRepository.ERROR_VOUCHER_RELEASE_FAILED ->
                R.string.booking_error_voucher_release
            error == BookingRepository.ERROR_BOOKING_RESOURCE_RELEASE_FAILED ->
                R.string.booking_error_cancel_resource_release
            error == BookingRepository.ERROR_BOOKING_REFUND_FAILED ->
                R.string.booking_error_refund_failed
            error.startsWith(BookingRepository.ERROR_BOOKING_STATUS_CONFLICT) ->
                R.string.booking_error_status_conflict
            error.matches(Regex("[A-Z0-9_:]+")) ->
                R.string.booking_error_operation_failed
            else -> return error
        }
        return getString(resourceId)
    }

    private fun showDatePicker() {
        val calendar = Calendar.getInstance()
        val currentStr = viewModel.selectedDate.value.orEmpty()
        if (currentStr.isNotBlank()) {
            try {
                val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
                val parsed = sdf.parse(currentStr)
                if (parsed != null) calendar.time = parsed
            } catch (_: Exception) {}
        }

        val datePicker = DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                val formatted = String.format(Locale.getDefault(), "%02d/%02d/%04d", dayOfMonth, month + 1, year)
                viewModel.setDate(formatted)
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        datePicker.datePicker.minDate = System.currentTimeMillis()
        datePicker.show()
    }

    private fun showTimePicker() {
        val calendar = Calendar.getInstance()
        val currentStr = viewModel.selectedTime.value.orEmpty()
        if (currentStr.isNotBlank()) {
            try {
                val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
                val parsed = sdf.parse(currentStr)
                if (parsed != null) calendar.time = parsed
            } catch (_: Exception) {}
        }

        val timePicker = TimePickerDialog(
            this,
            { _, hourOfDay, minute ->
                val formatted = String.format(Locale.getDefault(), "%02d:%02d", hourOfDay, minute)
                viewModel.setTime(formatted)
            },
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE),
            true
        )
        timePicker.show()
    }

    private fun showTablePicker() {
        val tables = viewModel.tables.value.orEmpty()
        val currentBooking = viewModel.booking.value
        val requiredGuests = currentBooking?.guests ?: 1L

        // Lọc các bàn có đủ sức chứa
        val eligibleTables = tables.filter { it.capacity >= requiredGuests }
        if (eligibleTables.isEmpty()) {
            SnackbarHelper.show(binding.root, "Không có bàn nào đủ sức chứa $requiredGuests khách")
            return
        }

        val tableNames = eligibleTables.map { table ->
            val statusNote = if (table.status == "booked") " (Đang có khách)" else " (Trống)"
            "${table.name} - Tầng ${table.floor} (${table.capacity} chỗ)$statusNote"
        }.toTypedArray()

        val selectedTable = viewModel.selectedTable.value
        val currentIndex = eligibleTables.indexOfFirst { it.id == selectedTable?.id }

        AlertDialog.Builder(this)
            .setTitle(R.string.booking_change_label_new_table)
            .setSingleChoiceItems(tableNames, currentIndex) { dialog, which ->
                val chosen = eligibleTables[which]
                viewModel.selectTable(chosen)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showCancelConfirmationDialog() {
        AppDialog.confirm(
            context = this,
            title = getString(R.string.booking_change_dialog_cancel_title),
            message = getString(R.string.booking_change_dialog_cancel_msg),
            positiveText = getString(R.string.booking_change_dialog_cancel_positive),
            negativeText = getString(R.string.booking_change_dialog_cancel_negative),
            destructive = true,
            onPositive = { viewModel.submitCancel() }
        )
    }
}
