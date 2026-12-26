package com.ute.quanlydatban.ui.owner

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.databinding.FragmentOwnerBookingListBinding
import com.ute.quanlydatban.util.AppDialog
import com.ute.quanlydatban.util.OwnerBookingFilter
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.BookingWithDetails
import com.ute.quanlydatban.viewmodel.OwnerBookingViewModel
import java.util.Calendar
import java.util.Locale

class OwnerBookingListFragment : Fragment() {

    private var _binding: FragmentOwnerBookingListBinding? = null
    private val binding get() = _binding!!

    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), OwnerBookingViewModel.Factory())[OwnerBookingViewModel::class.java]
    }

    private lateinit var bookingAdapter: OwnerBookingAdapter
    private var searchQuery: String = ""
    private var selectedDateFilter: String = ""

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOwnerBookingListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupTopBar()
        setupSearchAndDateFilter()
        setupStatusTabs()
        setupRecyclerView()
        setupRetryButton()
        observeViewModel()

        viewModel.loadRestaurantAndBookings()
    }

    override fun onResume() {
        super.onResume()
        val rId = viewModel.restaurant.value?.id.orEmpty()
        if (rId.isNotBlank()) {
            viewModel.loadBookingsForRestaurant(rId)
        }
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener {
            if (findNavController().currentDestination?.id != R.id.ownerOverviewFragment) {
                findNavController().navigate(R.id.ownerOverviewFragment)
            }
        }

    }

    private fun setupSearchAndDateFilter() {
        binding.etSearchCustomer.doAfterTextChanged { text ->
            searchQuery = text?.toString().orEmpty()
            updateClearButtonVisibility()
            renderBookings(viewModel.filteredBookings.value.orEmpty())
        }

        binding.btnPickDate.setOnClickListener {
            val cal = Calendar.getInstance()
            DatePickerDialog(
                requireContext(),
                { _, year, month, dayOfMonth ->
                    selectedDateFilter = String.format(Locale.ROOT, "%02d/%02d/%04d", dayOfMonth, month + 1, year)
                    binding.btnPickDate.text = selectedDateFilter
                    updateClearButtonVisibility()
                    renderBookings(viewModel.filteredBookings.value.orEmpty())
                },
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)
            ).show()
        }

        binding.btnClearFilter.setOnClickListener {
            searchQuery = ""
            selectedDateFilter = ""
            binding.etSearchCustomer.setText("")
            binding.btnPickDate.setText(R.string.owner_booking_filter_date_default)
            updateClearButtonVisibility()
            renderBookings(viewModel.filteredBookings.value.orEmpty())
        }
    }

    private fun updateClearButtonVisibility() {
        val hasFilter = searchQuery.isNotBlank() || selectedDateFilter.isNotBlank()
        binding.btnClearFilter.visibility = if (hasFilter) View.VISIBLE else View.GONE
    }

    private fun setupStatusTabs() {
        binding.tabWaiting.setOnClickListener {
            viewModel.selectTab(OwnerBookingViewModel.TAB_WAITING)
        }
        binding.tabConfirmed.setOnClickListener {
            viewModel.selectTab(OwnerBookingViewModel.TAB_CONFIRMED)
        }
        binding.tabArrived.setOnClickListener {
            viewModel.selectTab(OwnerBookingViewModel.TAB_ARRIVED)
        }
        binding.tabCancelled.setOnClickListener {
            viewModel.selectTab(OwnerBookingViewModel.TAB_CANCELLED)
        }
    }

    private fun setupRecyclerView() {
        bookingAdapter = OwnerBookingAdapter(
            onItemClick = { item ->
                val intent = Intent(requireContext(), OwnerBookingDetailActivity::class.java).apply {
                    putExtra(OwnerBookingDetailActivity.EXTRA_BOOKING_ID, item.booking.id)
                }
                startActivity(intent)
            },
            onConfirmClick = { item ->
                viewModel.confirmBooking(item.booking.id) { success ->
                    if (success) {
                        viewModel.restaurant.value?.id?.let(viewModel::loadBookingsForRestaurant)
                        SnackbarHelper.show(binding.root, getString(R.string.owner_booking_confirm_success))
                    }
                }
            },
            onRejectClick = { item ->
                showRejectConfirmDialog(item)
            }
        )

        binding.rvBookings.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = bookingAdapter
        }
        binding.rvBookings.post {
            val navHeight = requireActivity().findViewById<View>(R.id.llNavBottom)?.height ?: 0
            binding.rvBookings.setPadding(
                binding.rvBookings.paddingLeft,
                binding.rvBookings.paddingTop,
                binding.rvBookings.paddingRight,
                navHeight
            )
        }
    }

    private fun showRejectConfirmDialog(item: BookingWithDetails) {
        AppDialog.confirm(
            context = requireContext(),
            title = getString(R.string.owner_booking_reject_dialog_title),
            message = getString(R.string.owner_booking_reject_dialog_message),
            positiveText = getString(R.string.owner_booking_reject_dialog_btn_confirm),
            negativeText = getString(R.string.owner_booking_reject_dialog_btn_cancel),
            destructive = true,
            onPositive = {
                viewModel.rejectBooking(item.booking.id) { success ->
                    if (success) {
                        viewModel.restaurant.value?.id?.let(viewModel::loadBookingsForRestaurant)
                        SnackbarHelper.show(binding.root, getString(R.string.owner_booking_reject_success))
                    }
                }
            }
        )
    }

    private fun setupRetryButton() {
        binding.layoutStates.btnRetry.setOnClickListener {
            viewModel.loadRestaurantAndBookings()
        }
    }

    private fun observeViewModel() {
        viewModel.selectedTab.observe(viewLifecycleOwner) { tab ->
            updateTabUi(tab)
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading) {
                UiStateHelper.showLoading(binding.layoutStates.root)
                binding.llEmptyBookings.visibility = View.GONE
                binding.rvBookings.visibility = View.GONE
            }
        }

        viewModel.filteredBookings.observe(viewLifecycleOwner) { list ->
            renderBookings(list)
        }

        viewModel.errorMessage.observe(viewLifecycleOwner) { err ->
            if (err != null) {
                binding.llEmptyBookings.visibility = View.GONE
                val isActionError = err.startsWith(BookingRepository.ERROR_BOOKING_STATUS_CONFLICT) ||
                    err == BookingRepository.ERROR_BOOKING_PAST_SCHEDULE ||
                    err == BookingRepository.ERROR_VOUCHER_RELEASE_FAILED ||
                    err == BookingRepository.ERROR_BOOKING_RESOURCE_RELEASE_FAILED ||
                    err == BookingRepository.ERROR_BOOKING_OPERATION_FAILED
                if (isActionError) {
                    SnackbarHelper.show(binding.root, bookingErrorMessage(err))
                } else {
                    UiStateHelper.showError(binding.layoutStates.root, bookingErrorMessage(err))
                    binding.rvBookings.visibility = View.GONE
                }
                viewModel.clearMessages()
            }
        }

        viewModel.actionSuccessMessage.observe(viewLifecycleOwner) { msg ->
            if (msg != null) {
                SnackbarHelper.show(binding.root, msg)
                viewModel.clearMessages()
            }
        }
    }

    private fun renderBookings(rawList: List<BookingWithDetails>) {
        val loading = viewModel.isLoading.value ?: false
        if (loading) return

        val list = OwnerBookingFilter.filterBookings(rawList, searchQuery, selectedDateFilter)
        if (list.isEmpty()) {
            UiStateHelper.hideAll(binding.layoutStates.root)
            binding.layoutStates.root.visibility = View.GONE
            binding.llEmptyBookings.visibility = View.VISIBLE
            binding.rvBookings.visibility = View.GONE
        } else {
            UiStateHelper.hideAll(binding.layoutStates.root)
            binding.llEmptyBookings.visibility = View.GONE
            binding.rvBookings.visibility = View.VISIBLE
            bookingAdapter.submitList(list)
        }

        val tab = viewModel.selectedTab.value ?: OwnerBookingViewModel.TAB_WAITING
        binding.tvQueueSummary.text = when (tab) {
            OwnerBookingViewModel.TAB_WAITING -> getString(R.string.owner_booking_count_waiting, list.size)
            OwnerBookingViewModel.TAB_CONFIRMED -> getString(R.string.owner_booking_count_confirmed, list.size)
            OwnerBookingViewModel.TAB_ARRIVED -> getString(R.string.owner_booking_count_arrived, list.size)
            else -> getString(R.string.owner_booking_count_cancelled, list.size)
        }
    }

    private fun bookingErrorMessage(error: String): String {
        val resourceId = when {
            error == BookingRepository.ERROR_BOOKING_STATUS_CONFLICT ||
                error.startsWith("${BookingRepository.ERROR_BOOKING_STATUS_CONFLICT}:") ->
                R.string.booking_error_status_conflict
            error == BookingRepository.ERROR_BOOKING_PAST_SCHEDULE ->
                R.string.owner_booking_error_past_time
            error == BookingRepository.ERROR_VOUCHER_RELEASE_FAILED ->
                R.string.booking_error_voucher_release
            error == BookingRepository.ERROR_BOOKING_RESOURCE_RELEASE_FAILED ->
                R.string.booking_error_resource_release
            error.matches(Regex("[A-Z0-9_:]+")) ->
                R.string.booking_error_operation_failed
            else -> return error
        }
        return getString(resourceId)
    }

    private fun updateTabUi(selectedTab: Int) {
        val activeColor = ContextCompat.getColor(requireContext(), R.color.booktable_orange)
        val mutedColor = ContextCompat.getColor(requireContext(), R.color.booktable_muted)
        val orangeUnderline = ContextCompat.getColor(requireContext(), R.color.booktable_orange)
        val unselectedUnderline = ContextCompat.getColor(requireContext(), R.color.owner_booking_tab_unselected)

        // Reset all tabs
        binding.tvTabWaiting.setTextColor(if (selectedTab == OwnerBookingViewModel.TAB_WAITING) activeColor else mutedColor)
        binding.vTabUnderlineWaiting.setBackgroundColor(if (selectedTab == OwnerBookingViewModel.TAB_WAITING) orangeUnderline else unselectedUnderline)

        binding.tvTabConfirmed.setTextColor(if (selectedTab == OwnerBookingViewModel.TAB_CONFIRMED) activeColor else mutedColor)
        binding.vTabUnderlineConfirmed.setBackgroundColor(if (selectedTab == OwnerBookingViewModel.TAB_CONFIRMED) orangeUnderline else unselectedUnderline)

        binding.tvTabArrived.setTextColor(if (selectedTab == OwnerBookingViewModel.TAB_ARRIVED) activeColor else mutedColor)
        binding.vTabUnderlineArrived.setBackgroundColor(if (selectedTab == OwnerBookingViewModel.TAB_ARRIVED) orangeUnderline else unselectedUnderline)

        binding.tvTabCancelled.setTextColor(if (selectedTab == OwnerBookingViewModel.TAB_CANCELLED) activeColor else mutedColor)
        binding.vTabUnderlineCancelled.setBackgroundColor(if (selectedTab == OwnerBookingViewModel.TAB_CANCELLED) orangeUnderline else unselectedUnderline)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
