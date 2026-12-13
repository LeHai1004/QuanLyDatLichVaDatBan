package com.ute.quanlydatban.ui.owner

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.ServiceRequestStatus
import com.ute.quanlydatban.data.model.ServiceRequestType
import com.ute.quanlydatban.data.repository.OwnerRepository
import com.ute.quanlydatban.databinding.FragmentOwnerServiceRequestBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.OwnerDashboardBadgeViewModel
import com.ute.quanlydatban.viewmodel.OwnerServiceRequestViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OwnerServiceRequestFragment : Fragment() {

    private var _binding: FragmentOwnerServiceRequestBinding? = null
    private val binding get() = _binding!!

    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), OwnerServiceRequestViewModel.Factory())[OwnerServiceRequestViewModel::class.java]
    }
    private lateinit var badgeViewModel: OwnerDashboardBadgeViewModel

    private lateinit var adapter: OwnerTableGroupAdapter
    private var restaurantId: String = ""
    private var showHandled = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOwnerServiceRequestBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        badgeViewModel = ViewModelProvider(
            requireActivity(),
            OwnerDashboardBadgeViewModel.Factory(requireContext().applicationContext)
        )[OwnerDashboardBadgeViewModel::class.java]

        setupUI()
        observeViewModel()
        selectTab(showHandled)
        loadRestaurantId()
    }

    private fun loadRestaurantId() {
        OwnerRepository().getOwnerRestaurant { result ->
            result.onSuccess { res ->
                restaurantId = res.id
                if (restaurantId.isNotBlank()) {
                    badgeViewModel.markServiceViewed(restaurantId)
                    viewModel.startListening(restaurantId)
                }
            }.onFailure {
                UiStateHelper.showError(binding.layoutStates.root, getString(R.string.owner_service_load_failed))
            }
        }
    }

    private fun setupUI() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        adapter = OwnerTableGroupAdapter { row ->
            val args = Bundle().apply {
                putString(OwnerServiceRequestDetailFragment.ARG_BOOKING_ID, row.bookingId)
                putString(OwnerServiceRequestDetailFragment.ARG_BOOKING_TITLE, row.title)
            }
            findNavController().navigate(R.id.ownerServiceRequestDetailFragment, args)
        }

        binding.tvTabActive.setOnClickListener { selectTab(false) }
        binding.tvTabDone.setOnClickListener { selectTab(true) }

        binding.rvRequests.layoutManager = LinearLayoutManager(requireContext())
        binding.rvRequests.adapter = adapter

        binding.layoutStates.btnRetry.setOnClickListener {
            if (restaurantId.isNotBlank()) {
                viewModel.startListening(restaurantId)
            } else {
                loadRestaurantId()
            }
        }
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading) {
                UiStateHelper.showLoading(binding.layoutStates.root)
                binding.rvRequests.visibility = View.GONE
                binding.tvEmptyRequests.visibility = View.GONE
            } else {
                renderRequests(viewModel.requests.value.orEmpty())
            }
        }

        viewModel.requests.observe(viewLifecycleOwner) { list -> renderRequests(list) }

        viewModel.errorMessage.observe(viewLifecycleOwner) { err ->
            if (!err.isNullOrBlank()) {
                val message = getString(R.string.owner_service_requests_load_failed)
                UiStateHelper.showError(binding.layoutStates.root, message)
                binding.rvRequests.visibility = View.GONE
                binding.tvEmptyRequests.visibility = View.GONE
                SnackbarHelper.show(binding.root, message) {
                    if (restaurantId.isNotBlank()) viewModel.startListening(restaurantId)
                }
                viewModel.clearError()
            }
        }
    }

    private fun renderRequests(list: List<com.ute.quanlydatban.viewmodel.OwnerServiceRequestDisplay>) {
        if (viewModel.isLoading.value == true || viewModel.errorMessage.value != null) return
        val selected = list.filter { (it.request.status == ServiceRequestStatus.HANDLED) == showHandled }
        val groups = selected.groupBy { it.bookingId }
            .mapNotNull { (bookingId, items) ->
                val latest = items.maxByOrNull { it.request.createdAt } ?: return@mapNotNull null
                val pending = items.filter { it.request.status != ServiceRequestStatus.HANDLED }
                val oldestPending = pending.minOfOrNull { it.request.createdAt }
                val ageMinutes = oldestPending?.let { ((System.currentTimeMillis() - it).coerceAtLeast(0L) / 60_000L) } ?: 0L
                val customerName = latest.customerName.ifBlank {
                    getString(R.string.owner_booking_guest_fallback, bookingId.takeLast(4))
                }
                val tableName = latest.tableName.ifEmpty { getString(R.string.owner_service_table_fallback) }
                val tableLabel = latest.floor?.let { floor ->
                    getString(R.string.owner_service_table_title_format, tableName, floor)
                } ?: getString(R.string.owner_booking_table_only_format, tableName)
                val subtitle = if (latest.bookingTimeText.isNotBlank()) {
                    getString(
                        R.string.owner_booking_meta_format,
                        tableLabel,
                        getString(R.string.owner_booking_time_format, latest.bookingTimeText)
                    )
                } else {
                    tableLabel
                }
                val latestType = when (latest.request.type) {
                    ServiceRequestType.WATER -> getString(R.string.service_request_btn_water)
                    ServiceRequestType.BILL -> getString(R.string.service_request_btn_bill)
                    else -> getString(R.string.service_request_btn_call_staff)
                }
                val summary = if (showHandled) getString(R.string.owner_service_handled_count_format, items.size, latestType)
                else getString(R.string.owner_service_pending_summary_format, getString(R.string.owner_service_pending_count_format, pending.size), latestType)
                val sortTimestamp = if (showHandled) {
                    items.mapNotNull { (it.request.handledAt.takeIf { t -> t > 0L } ?: it.request.createdAt).takeIf { t -> t > 0L } }
                        .maxOrNull() ?: Long.MIN_VALUE
                } else {
                    pending.mapNotNull { it.request.createdAt.takeIf { t -> t > 0L } }.maxOrNull() ?: Long.MIN_VALUE
                }
                OwnerTableGroupRow(
                    bookingId = bookingId,
                    tableId = latest.tableId,
                    title = customerName,
                    subtitle = subtitle,
                    summary = summary,
                    waitText = if (showHandled || oldestPending == null) getString(R.string.owner_service_wait_hidden) else formatWait(oldestPending, ageMinutes),
                    count = if (showHandled) items.size else pending.size
                ) to sortTimestamp
            }
            .sortedByDescending { it.second }
            .map { it.first }
        adapter.submitList(groups)
        binding.tvEmptyRequests.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
        binding.rvRequests.visibility = if (groups.isNotEmpty()) View.VISIBLE else View.GONE
        UiStateHelper.hideAll(binding.layoutStates.root)
    }

    private fun formatWait(createdAt: Long, minutes: Long): String = when {
        minutes >= 24 * 60 -> getString(
            R.string.service_request_time_sent_format,
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(createdAt))
        )
        minutes >= 60 -> getString(R.string.service_request_time_hours_format, minutes / 60)
        else -> getString(R.string.service_request_time_minutes_format, minutes)
    }

    private fun selectTab(handled: Boolean) {
        showHandled = handled
        binding.tvTabActive.setTextColor(ContextCompat.getColor(requireContext(), if (handled) R.color.booktable_muted else R.color.booktable_orange))
        binding.tvTabDone.setTextColor(ContextCompat.getColor(requireContext(), if (handled) R.color.booktable_orange else R.color.booktable_muted))
        renderRequests(viewModel.requests.value.orEmpty())
    }

    override fun onStart() {
        super.onStart()
        if (restaurantId.isNotBlank()) {
            viewModel.startListening(restaurantId)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopListening()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
