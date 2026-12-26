package com.ute.quanlydatban.ui.customer.booking

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.databinding.FragmentBookingBinding
import com.ute.quanlydatban.util.BookingValidationError
import com.ute.quanlydatban.util.BookingValidator
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.BookingViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class BookingFragment : Fragment() {

    private var _binding: FragmentBookingBinding? = null
    private val binding get() = _binding!!

    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), BookingViewModel.Factory())[BookingViewModel::class.java]
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBookingBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initDataFromArgs()
        setupHeader()
        setupDateOptions()
        setupTimeOptions()
        setupGuestOptions()
        setupValidationInputs()
        setupNoteField()
        setupContinueButton()
        observeViewModel()
    }

    private fun initDataFromArgs() {
        val restaurantId = arguments?.getString(BookingActivity.EXTRA_RESTAURANT_ID)
            ?: activity?.intent?.getStringExtra(BookingActivity.EXTRA_RESTAURANT_ID).orEmpty()

        if (restaurantId.isEmpty()) {
            SnackbarHelper.show(binding.root, getString(R.string.restaurant_not_found))
            activity?.finish()
            return
        }

        val name = arguments?.getString(BookingActivity.EXTRA_RESTAURANT_NAME)
            ?: activity?.intent?.getStringExtra(BookingActivity.EXTRA_RESTAURANT_NAME)
        val address = arguments?.getString(BookingActivity.EXTRA_RESTAURANT_ADDRESS)
            ?: activity?.intent?.getStringExtra(BookingActivity.EXTRA_RESTAURANT_ADDRESS)
        val openTime = arguments?.getString(BookingActivity.EXTRA_RESTAURANT_OPEN_TIME)
            ?: activity?.intent?.getStringExtra(BookingActivity.EXTRA_RESTAURANT_OPEN_TIME)
        val closeTime = arguments?.getString(BookingActivity.EXTRA_RESTAURANT_CLOSE_TIME)
            ?: activity?.intent?.getStringExtra(BookingActivity.EXTRA_RESTAURANT_CLOSE_TIME)
        val deposit = arguments?.getLong(BookingActivity.EXTRA_DEPOSIT_AMOUNT, 100_000L)
            ?: activity?.intent?.getLongExtra(BookingActivity.EXTRA_DEPOSIT_AMOUNT, 100_000L)
        val guests = arguments?.getLong("guests", 0L).takeIf { it != null && it > 0L }
            ?: activity?.intent?.getLongExtra("guests", 0L).takeIf { it != null && it > 0L }

        viewModel.initRestaurant(restaurantId, name, address, openTime, closeTime, deposit)
        if (guests != null) {
            viewModel.setGuests(guests)
        }
    }

    private fun setupHeader() {
        binding.btnBack.setOnClickListener {
            // Nút quay lại ở BookingFragment phải về RestaurantDetail
            activity?.finish()
        }
    }

    private fun setupDateOptions() {
        val container = binding.llDateOptions
        container.removeAllViews()

        val vnTimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        val calendar = Calendar.getInstance(vnTimeZone)
        val fullDateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).apply { timeZone = vnTimeZone }
        val dayNumFormat = SimpleDateFormat("dd", Locale.getDefault()).apply { timeZone = vnTimeZone }
        val monthYearFormat = SimpleDateFormat("'Tháng' MM, yyyy", Locale("vi", "VN")).apply { timeZone = vnTimeZone }

        binding.tvMonthYear.text = monthYearFormat.format(calendar.time)

        val daysOfWeekVi = mapOf(
            Calendar.MONDAY to "T2",
            Calendar.TUESDAY to "T3",
            Calendar.WEDNESDAY to "T4",
            Calendar.THURSDAY to "T5",
            Calendar.FRIDAY to "T6",
            Calendar.SATURDAY to "T7",
            Calendar.SUNDAY to "CN"
        )

        val dateViews = mutableListOf<Pair<String, View>>()

        for (i in 0 until 7) {
            val dateStr = fullDateFormat.format(calendar.time)
            val dayNum = dayNumFormat.format(calendar.time)
            val dow = daysOfWeekVi[calendar.get(Calendar.DAY_OF_WEEK)] ?: "T2"

            val cell = LinearLayout(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, resources.getDimensionPixelSize(R.dimen.booking_date_cell_height), 1f).apply {
                    setMargins(3, 0, 3, 0)
                }
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(R.drawable.bg_booking_date_normal)
                isClickable = true
                isFocusable = true
            }

            val tvDow = TextView(requireContext()).apply {
                text = dow
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
            }

            val tvDay = TextView(requireContext()).apply {
                text = dayNum
                textSize = 16f
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_dark))
            }

            cell.addView(tvDow)
            cell.addView(tvDay)

            cell.setOnClickListener {
                viewModel.setDate(dateStr)
            }

            container.addView(cell)
            dateViews.add(dateStr to cell)

            calendar.add(Calendar.DAY_OF_YEAR, 1)
        }

        // Chọn ngày đầu tiên (hôm nay) làm mặc định nếu chưa chọn
        if (viewModel.selectedDate.value == null && dateViews.isNotEmpty()) {
            viewModel.setDate(dateViews.first().first)
        }

        viewModel.selectedDate.observe(viewLifecycleOwner) { selected ->
            dateViews.forEach { (dateStr, view) ->
                val isSelected = dateStr == selected
                val cell = view as LinearLayout
                val tvDow = cell.getChildAt(0) as TextView
                val tvDay = cell.getChildAt(1) as TextView

                if (isSelected) {
                    cell.setBackgroundResource(R.drawable.bg_booking_date_selected)
                    tvDow.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                    tvDay.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                } else {
                    cell.setBackgroundResource(R.drawable.bg_booking_date_normal)
                    tvDow.setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
                    tvDay.setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_dark))
                }
            }
        }
    }

    private fun setupTimeOptions() {
        val container = binding.flTimeOptions
        container.removeAllViews()

        val timeSlots = listOf(
            "11:00", "11:30", "12:00", "12:30",
            "17:30", "18:00", "18:30", "19:00", "19:30", "20:00", "20:30"
        )

        val timeViews = mutableListOf<Pair<String, TextView>>()

        timeSlots.forEach { timeStr ->
            val chip = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    resources.getDimensionPixelSize(R.dimen.booking_chip_height)
                ).apply {
                    marginEnd = resources.getDimensionPixelSize(R.dimen.booking_chip_gap)
                }
                text = timeStr
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(
                    resources.getDimensionPixelSize(R.dimen.booking_chip_padding_h),
                    0,
                    resources.getDimensionPixelSize(R.dimen.booking_chip_padding_h),
                    0
                )
                setBackgroundResource(R.drawable.bg_booking_chip_normal)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    viewModel.setTime(timeStr)
                }
            }

            container.addView(chip)
            timeViews.add(timeStr to chip)
        }

        val clockIconSize = resources.getDimensionPixelSize(R.dimen.booking_time_chip_icon_size)
        val clockDrawable = ContextCompat.getDrawable(requireContext(), R.drawable.ic_clock)?.mutate()?.apply {
            setBounds(0, 0, clockIconSize, clockIconSize)
        }
        val customTimeChip = TextView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                resources.getDimensionPixelSize(R.dimen.booking_chip_height)
            )
            text = getString(R.string.booking_time_other)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(
                resources.getDimensionPixelSize(R.dimen.booking_chip_padding_h),
                0,
                resources.getDimensionPixelSize(R.dimen.booking_chip_padding_h),
                0
            )
            compoundDrawablePadding = resources.getDimensionPixelSize(R.dimen.booking_time_chip_icon_padding)
            setCompoundDrawables(clockDrawable, null, null, null)
            setBackgroundResource(R.drawable.bg_booking_chip_normal)
            setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                openCustomTimePicker()
            }
        }
        container.addView(customTimeChip)

        if (viewModel.selectedTime.value == null) {
            val date = viewModel.selectedDate.value
            val defaultTime = if (viewModel.validateTimeSelection(date, "18:30") == null) {
                "18:30"
            } else {
                timeSlots.firstOrNull { viewModel.validateTimeSelection(date, it) == null }.orEmpty()
            }
            viewModel.setTime(defaultTime)
        }

        fun updateChips() {
            val selected = viewModel.selectedTime.value.orEmpty()
            val date = viewModel.selectedDate.value
            val res = viewModel.restaurant.value

            timeViews.forEach { (timeStr, chip) ->
                val isValid = viewModel.validateTimeSelection(date, timeStr, res) == null
                val isSelected = isValid && timeStr == selected
                chip.isEnabled = isValid
                chip.isClickable = isValid
                chip.alpha = if (isValid) 1.0f else 0.4f
                if (isSelected) {
                    chip.setBackgroundResource(R.drawable.bg_booking_chip_selected)
                    chip.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                    chip.paint.isFakeBoldText = true
                } else {
                    chip.setBackgroundResource(R.drawable.bg_booking_chip_normal)
                    chip.setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
                    chip.paint.isFakeBoldText = false
                }
            }

            val isCustomSelected = selected.isNotBlank() &&
                selected !in timeSlots &&
                viewModel.validateTimeSelection(date, selected, res) == null
            customTimeChip.text = if (isCustomSelected) selected else getString(R.string.booking_time_other)
            val customTextColor = ContextCompat.getColor(
                requireContext(),
                if (isCustomSelected) R.color.white else R.color.booktable_muted
            )
            customTimeChip.setBackgroundResource(
                if (isCustomSelected) R.drawable.bg_booking_chip_selected else R.drawable.bg_booking_chip_normal
            )
            customTimeChip.setTextColor(customTextColor)
            customTimeChip.paint.isFakeBoldText = isCustomSelected
            clockDrawable?.let { DrawableCompat.setTint(it, customTextColor) }

            val targetChip = timeViews.firstOrNull { it.first == selected }?.second
                ?: if (isCustomSelected) customTimeChip else null
            targetChip?.post {
                if (_binding == null) return@post
                val scrollX = (targetChip.left - (binding.hsvTimeOptions.width - targetChip.width) / 2)
                    .coerceAtLeast(0)
                binding.hsvTimeOptions.smoothScrollTo(scrollX, 0)
            }
            updateContinueButtonState()
        }

        viewModel.selectedTime.observe(viewLifecycleOwner) { updateChips() }
        viewModel.selectedDate.observe(viewLifecycleOwner) { updateChips() }
        viewModel.restaurant.observe(viewLifecycleOwner) { updateChips() }
    }

    private fun openCustomTimePicker() {
        val current = viewModel.selectedTime.value.orEmpty()
        val parts = current.split(":")
        val initialHour = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 0..23 } ?: 19
        val initialMinute = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..59 } ?: 0

        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .setHour(initialHour)
            .setMinute(initialMinute)
            .setTitleText(R.string.booking_custom_time_picker_title)
            .build()

        picker.addOnPositiveButtonClickListener {
            val pickedTime = String.format(Locale.ROOT, "%02d:%02d", picker.hour, picker.minute)
            val error = viewModel.validateTimeSelection(viewModel.selectedDate.value, pickedTime)
            if (error != null) {
                SnackbarHelper.show(binding.root, bookingErrorMessage(error))
            } else {
                viewModel.setTime(pickedTime)
            }
        }
        picker.show(childFragmentManager, TAG_TIME_PICKER)
    }

    private fun updateContinueButtonState() {
        val date = viewModel.selectedDate.value
        val time = viewModel.selectedTime.value
        val valid = !date.isNullOrBlank() &&
            !time.isNullOrBlank() &&
            viewModel.validateTimeSelection(date, time) == null
        binding.btnContinue.isEnabled = valid
        binding.btnContinue.alpha = if (valid) 1.0f else 0.5f
    }

    private fun setupGuestOptions() {
        val container = binding.llGuestOptions
        container.removeAllViews()

        val guestCounts = listOf(
            2L to getString(R.string.booking_guest_format, 2),
            4L to getString(R.string.booking_guest_format, 4),
            6L to getString(R.string.booking_guest_format, 6),
            8L to getString(R.string.booking_guest_8plus)
        )

        val guestViews = mutableListOf<Pair<Long, TextView>>()

        guestCounts.forEach { (count, label) ->
            val chip = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    resources.getDimensionPixelSize(R.dimen.booking_chip_height)
                ).apply {
                    marginEnd = resources.getDimensionPixelSize(R.dimen.booking_chip_gap)
                }
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(
                    resources.getDimensionPixelSize(R.dimen.booking_chip_padding_h),
                    0,
                    resources.getDimensionPixelSize(R.dimen.booking_chip_padding_h),
                    0
                )
                setBackgroundResource(R.drawable.bg_booking_chip_normal)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    viewModel.setGuests(count)
                    binding.etGuestCount.setText(count.toString())
                    binding.tilGuestCount.error = null
                }
            }

            container.addView(chip)
            guestViews.add(count to chip)
        }

        viewModel.selectedGuests.observe(viewLifecycleOwner) { selectedCount ->
            guestViews.forEach { (count, chip) ->
                val isSelected = count == selectedCount
                if (isSelected) {
                    chip.setBackgroundResource(R.drawable.bg_booking_chip_selected)
                    chip.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
                    chip.paint.isFakeBoldText = true
                } else {
                    chip.setBackgroundResource(R.drawable.bg_booking_chip_normal)
                    chip.setTextColor(ContextCompat.getColor(requireContext(), R.color.booktable_muted))
                    chip.paint.isFakeBoldText = false
                }
            }
        }
    }

    private fun setupValidationInputs() {
        // Khởi tạo ô số khách theo lựa chọn mặc định của ViewModel để người dùng dễ sửa.
        if (binding.etGuestCount.text.isNullOrBlank()) {
            val initialGuests = viewModel.selectedGuests.value ?: 4L
            binding.etGuestCount.setText(initialGuests.toString())
        }

        // Xóa lỗi ngay khi người dùng chỉnh sửa lại dữ liệu.
        binding.etGuestCount.doAfterTextChanged {
            binding.tilGuestCount.error = null
        }
        binding.etCustomerName.doAfterTextChanged {
            binding.tilCustomerName.error = null
        }
        binding.etCustomerPhone.doAfterTextChanged {
            binding.tilCustomerPhone.error = null
        }
        binding.etCustomerEmail.doAfterTextChanged {
            binding.tilCustomerEmail.error = null
        }
    }

    private fun setupNoteField() {
        binding.etNote.setText(viewModel.note.value.orEmpty())
        binding.etNote.doAfterTextChanged { text ->
            viewModel.setNote(text?.toString().orEmpty())
        }
    }

    private fun setupContinueButton() {
        binding.btnContinue.setOnClickListener {
            val res = viewModel.restaurant.value
            val validation = BookingValidator.validate(
                date = viewModel.selectedDate.value.orEmpty(),
                time = viewModel.selectedTime.value.orEmpty(),
                guestsText = binding.etGuestCount.text?.toString().orEmpty(),
                customerName = binding.etCustomerName.text?.toString().orEmpty(),
                customerPhone = binding.etCustomerPhone.text?.toString().orEmpty(),
                customerEmail = binding.etCustomerEmail.text?.toString().orEmpty(),
                openTime = res?.openTime.takeUnless { it.isNullOrBlank() } ?: BookingValidator.DEFAULT_OPEN_TIME,
                closeTime = res?.closeTime.takeUnless { it.isNullOrBlank() } ?: BookingValidator.DEFAULT_CLOSE_TIME
            )

            // Gắn lỗi tiếng Việt trực tiếp lên từng ô nhập tương ứng.
            binding.tilGuestCount.error = validation.guestsError?.let(::validationErrorMessage)
            binding.tilCustomerName.error = validation.nameError?.let(::validationErrorMessage)
            binding.tilCustomerPhone.error = validation.phoneError?.let(::validationErrorMessage)
            binding.tilCustomerEmail.error = validation.emailError?.let(::validationErrorMessage)

            if (!validation.isValid) {
                val firstErrorMsg = validation.firstError()
                    ?.let(::validationErrorMessage)
                    ?: getString(R.string.booking_error_check_form)
                SnackbarHelper.showError(binding.root, firstErrorMsg)
                return@setOnClickListener
            }

            // Đồng bộ số khách đã kiểm tra hợp lệ trước khi tiếp tục luồng sẵn có.
            validation.parsedGuests?.let { viewModel.setGuests(it.toLong()) }

            if (viewModel.validateStep1()) {
                val restaurantId = viewModel.restaurant.value?.id.orEmpty()
                val bundle = Bundle().apply {
                    putString("restaurantId", restaurantId)
                }
                findNavController().navigate(
                    R.id.action_bookingFragment_to_tableSelectFragment,
                    bundle
                )
            }
        }
    }

    private fun validationErrorMessage(error: BookingValidationError): String = when (error) {
        BookingValidationError.DATE_EMPTY -> getString(R.string.booking_error_no_date)
        BookingValidationError.DATE_INVALID -> getString(R.string.booking_error_date_invalid)
        BookingValidationError.TIME_EMPTY -> getString(R.string.booking_error_no_time)
        BookingValidationError.TIME_INVALID -> getString(R.string.booking_error_time_invalid)
        BookingValidationError.PAST_DATE_TIME -> getString(R.string.booking_error_past_date_time)
        BookingValidationError.OUTSIDE_OPEN_HOURS -> {
            val res = viewModel.restaurant.value
            val open = res?.openTime.takeUnless { it.isNullOrBlank() } ?: BookingValidator.DEFAULT_OPEN_TIME
            val close = res?.closeTime.takeUnless { it.isNullOrBlank() } ?: BookingValidator.DEFAULT_CLOSE_TIME
            getString(R.string.booking_error_outside_hours_format, open, close)
        }
        BookingValidationError.GUESTS_EMPTY -> getString(R.string.booking_error_guests_empty)
        BookingValidationError.GUESTS_NOT_NUMBER -> getString(R.string.booking_error_guests_not_number)
        BookingValidationError.GUESTS_OUT_OF_RANGE -> getString(
            R.string.booking_error_guests_range,
            BookingValidator.MIN_GUESTS,
            BookingValidator.MAX_GUESTS
        )
        BookingValidationError.NAME_EMPTY -> getString(R.string.booking_error_name_empty)
        BookingValidationError.NAME_TOO_SHORT -> getString(
            R.string.booking_error_name_too_short,
            BookingValidator.MIN_NAME_LENGTH
        )
        BookingValidationError.PHONE_EMPTY -> getString(R.string.booking_error_phone_empty)
        BookingValidationError.PHONE_INVALID -> getString(R.string.booking_error_phone_invalid)
        BookingValidationError.EMAIL_INVALID -> getString(R.string.booking_error_email_invalid)
    }

    private fun observeViewModel() {
        viewModel.restaurant.observe(viewLifecycleOwner) { res ->
            if (res != null) {
                binding.tvRestaurantName.text = res.name
                binding.tvRestaurantAddress.text = res.address
            }
        }

        viewModel.errorMessage.observe(viewLifecycleOwner) { err ->
            if (err != null) {
                SnackbarHelper.show(binding.root, bookingErrorMessage(err))
                viewModel.clearMessages()
            }
        }
    }

    private fun bookingErrorMessage(error: String): String = when (error) {
        BookingViewModel.ERROR_NO_DATE -> getString(R.string.booking_error_no_date)
        BookingViewModel.ERROR_NO_TIME -> getString(R.string.booking_error_no_time)
        BookingViewModel.ERROR_MIN_LEAD_TIME -> getString(R.string.booking_error_min_lead_time)
        BookingViewModel.ERROR_OUTSIDE_HOURS -> {
            val res = viewModel.restaurant.value
            getString(
                R.string.booking_error_outside_hours_format,
                res?.openTime.orEmpty(),
                res?.closeTime.orEmpty()
            )
        }
        BookingViewModel.ERROR_SELECTED_TIME_PASSED ->
            getString(R.string.booking_error_selected_time_passed)
        BookingRepository.ERROR_INVALID_SCHEDULE -> getString(R.string.booking_error_invalid_schedule)
        BookingRepository.ERROR_TABLES_LOAD_FAILED -> getString(R.string.booking_error_tables_load)
        BookingRepository.ERROR_SLOT_CONFLICT -> getString(R.string.booking_change_error_conflict)
        BookingRepository.ERROR_BOOKING_OPERATION_FAILED,
        BookingRepository.ERROR_BOOKING_INVALID -> getString(R.string.booking_error_operation_failed)
        else -> error
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG_TIME_PICKER = "booking_custom_time_picker"
    }
}
