package com.ute.quanlydatban.ui.owner

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.databinding.FragmentOwnerKitchenBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.OwnerDashboardBadgeViewModel
import com.ute.quanlydatban.viewmodel.KitchenItemDisplay
import com.ute.quanlydatban.viewmodel.OwnerKitchenViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OwnerKitchenFragment : Fragment() {
    private var _binding: FragmentOwnerKitchenBinding? = null
    private val binding get() = _binding!!
    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), OwnerKitchenViewModel.Factory())[OwnerKitchenViewModel::class.java]
    }
    private lateinit var badgeViewModel: OwnerDashboardBadgeViewModel
    private lateinit var adapter: OwnerTableGroupAdapter
    private var restaurantId = ""
    private var selectedTab = OwnerKitchenViewModel.TAB_ACTIVE
    private var hasMarkedKitchenView = false
    private var kitchenListenerStartedForView = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentOwnerKitchenBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        badgeViewModel = ViewModelProvider(
            requireActivity(),
            OwnerDashboardBadgeViewModel.Factory(requireContext().applicationContext)
        )[OwnerDashboardBadgeViewModel::class.java]
        hasMarkedKitchenView = false
        kitchenListenerStartedForView = false
        adapter = OwnerTableGroupAdapter { row ->
            findNavController().navigate(
                R.id.ownerKitchenDetailFragment,
                Bundle().apply {
                    putString(OwnerKitchenDetailFragment.ARG_BOOKING_ID, row.bookingId)
                    putString(OwnerKitchenDetailFragment.ARG_BOOKING_TITLE, row.title)
                    putBoolean(OwnerKitchenDetailFragment.ARG_OPENED_FROM_ACTIVE, selectedTab == OwnerKitchenViewModel.TAB_ACTIVE)
                }
            )
        }
        binding.rvKitchen.layoutManager = LinearLayoutManager(requireContext())
        binding.rvKitchen.adapter = adapter
        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.tvTabActive.setOnClickListener { selectTab(OwnerKitchenViewModel.TAB_ACTIVE) }
        binding.tvTabDone.setOnClickListener { selectTab(OwnerKitchenViewModel.TAB_DONE) }
        binding.layoutStates.btnRetry.setOnClickListener { loadRestaurantId() }
        observeViewModel()
        selectTab(selectedTab)
        loadRestaurantId()
    }

    private fun loadRestaurantId() {
        UiStateHelper.showLoading(binding.layoutStates.root)
        viewModel.getOwnerRestaurant { result ->
            result.onSuccess { restaurant ->
                if (restaurant.id.isBlank()) {
                    showError()
                } else {
                    restaurantId = restaurant.id
                    kitchenListenerStartedForView = true
                    viewModel.startListening(restaurantId)
                    markKitchenViewedIfReady(viewModel.kitchenItems.value.orEmpty())
                }
            }.onFailure { showError() }
        }
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading) UiStateHelper.showLoading(binding.layoutStates.root)
            else renderGroups(viewModel.kitchenItems.value.orEmpty())
        }
        viewModel.kitchenItems.observe(viewLifecycleOwner) { items ->
            markKitchenViewedIfReady(items)
            renderGroups(items)
        }
        viewModel.errorMessage.observe(viewLifecycleOwner) { error ->
            if (!error.isNullOrBlank()) {
                showError()
                viewModel.clearError()
            }
        }
    }

    private fun renderGroups(items: List<KitchenItemDisplay>) {
        if (viewModel.isLoading.value == true || viewModel.errorMessage.value != null) return
        val groups = items.groupBy { it.bookingId }
            .mapNotNull { (bookingId, bookingItems) ->
                val activeItems = bookingItems.filter { OrderItemStatus.from(it.orderItem.status) != OrderItemStatus.SERVED }
                val isDone = activeItems.isEmpty()
                if ((selectedTab == OwnerKitchenViewModel.TAB_DONE) != isDone) return@mapNotNull null
                val unfinishedCount = activeItems.size
                val waitingCount = activeItems.count {
                    val status = OrderItemStatus.from(it.orderItem.status)
                    status == OrderItemStatus.WAITING || status == OrderItemStatus.COOKING
                }
                val oldest = activeItems.mapNotNull { it.createdAt.takeIf { timestamp -> timestamp > 0L } }.minOrNull()
                val firstItem = bookingItems.firstOrNull() ?: return@mapNotNull null
                val customerName = firstItem.customerName.ifBlank {
                    getString(R.string.owner_booking_guest_fallback, bookingId.takeLast(4))
                }
                val tableLabel = firstItem.floor?.let { floor ->
                    getString(R.string.owner_service_table_title_format, firstItem.tableName, floor)
                } ?: getString(R.string.owner_booking_table_only_format, firstItem.tableName)
                val subtitle = if (firstItem.bookingTimeText.isNotBlank()) {
                    getString(
                        R.string.owner_booking_meta_format,
                        tableLabel,
                        getString(R.string.owner_booking_time_format, firstItem.bookingTimeText)
                    )
                } else {
                    tableLabel
                }
                val waitText = oldest?.let(::formatWait).orEmpty()
                val sortTimestamp = if (selectedTab == OwnerKitchenViewModel.TAB_DONE) {
                    bookingItems.mapNotNull { it.createdAt.takeIf { timestamp -> timestamp > 0L } }.maxOrNull() ?: Long.MIN_VALUE
                } else {
                    activeItems.mapNotNull { it.createdAt.takeIf { timestamp -> timestamp > 0L } }.maxOrNull() ?: Long.MIN_VALUE
                }
                OwnerTableGroupRow(
                    bookingId = bookingId,
                    tableId = firstItem.tableId,
                    title = customerName,
                    subtitle = subtitle,
                    summary = getString(R.string.owner_kitchen_waiting_count, waitingCount),
                    waitText = if (selectedTab == OwnerKitchenViewModel.TAB_DONE || waitText.isBlank()) ""
                    else getString(R.string.owner_kitchen_wait_longest, waitText),
                    count = unfinishedCount
                ) to sortTimestamp
            }
            .sortedByDescending { it.second }
            .map { it.first }
        adapter.submitList(groups)
        binding.rvKitchen.visibility = if (groups.isNotEmpty()) View.VISIBLE else View.GONE
        binding.tvEmptyKitchen.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
        UiStateHelper.hideAll(binding.layoutStates.root)
    }

    private fun formatWait(createdAt: Long): String {
        val elapsed = (System.currentTimeMillis() - createdAt).coerceAtLeast(0L)
        val minutes = elapsed / 60_000L
        return when {
            minutes < 60 -> getString(R.string.owner_kitchen_minutes, minutes)
            minutes < 24 * 60 -> getString(R.string.owner_kitchen_hours, minutes / 60)
            else -> getString(
                R.string.owner_kitchen_sent_at,
                SimpleDateFormat(getString(R.string.owner_kitchen_date_pattern), Locale.getDefault()).format(Date(createdAt))
            )
        }
    }

    private fun markKitchenViewedIfReady(items: List<KitchenItemDisplay>) {
        if (hasMarkedKitchenView ||
            !kitchenListenerStartedForView ||
            restaurantId.isBlank() ||
            !viewModel.hasLoadedRestaurant(restaurantId) ||
            viewModel.isLoading.value == true ||
            !viewModel.errorMessage.value.isNullOrBlank()
        ) {
            return
        }
        badgeViewModel.markKitchenViewed(restaurantId, items)
        hasMarkedKitchenView = true
    }

    private fun selectTab(tab: Int) {
        selectedTab = tab
        val active = tab == OwnerKitchenViewModel.TAB_ACTIVE
        binding.tvTabActive.setTextColor(ContextCompat.getColor(requireContext(), if (active) R.color.booktable_orange else R.color.booktable_muted))
        binding.tvTabDone.setTextColor(ContextCompat.getColor(requireContext(), if (active) R.color.booktable_muted else R.color.booktable_orange))
        renderGroups(viewModel.kitchenItems.value.orEmpty())
    }

    private fun showError() {
        UiStateHelper.showError(binding.layoutStates.root, getString(R.string.owner_kitchen_load_failed))
        binding.rvKitchen.visibility = View.GONE
        binding.tvEmptyKitchen.visibility = View.GONE
        SnackbarHelper.show(binding.root, getString(R.string.owner_kitchen_load_failed))
    }

    override fun onStart() {
        super.onStart()
        if (viewModel.consumeDoneTabRequest()) selectTab(OwnerKitchenViewModel.TAB_DONE)
        if (restaurantId.isNotBlank()) {
            kitchenListenerStartedForView = true
            viewModel.startListening(restaurantId)
            markKitchenViewedIfReady(viewModel.kitchenItems.value.orEmpty())
        }
    }

    override fun onStop() {
        viewModel.stopListening()
        super.onStop()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }
}
