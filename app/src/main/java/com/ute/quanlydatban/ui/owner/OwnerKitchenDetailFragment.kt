package com.ute.quanlydatban.ui.owner

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.repository.OrderRepository
import com.ute.quanlydatban.databinding.FragmentOwnerKitchenDetailBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.KitchenItemDisplay
import com.ute.quanlydatban.viewmodel.OwnerKitchenViewModel

class OwnerKitchenDetailFragment : Fragment() {
    private var _binding: FragmentOwnerKitchenDetailBinding? = null
    private val binding get() = _binding!!
    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), OwnerKitchenViewModel.Factory())[OwnerKitchenViewModel::class.java]
    }
    private lateinit var adapter: OwnerKitchenAdapter
    private var restaurantId = ""
    private var rows: List<KitchenItemDisplay> = emptyList()
    private var completedAndReturned = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentOwnerKitchenDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.tvTitle.text = requireArguments().getString(ARG_BOOKING_TITLE).orEmpty()
        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        adapter = OwnerKitchenAdapter { item, nextStatus ->
            viewModel.transitionStatus(item, nextStatus) { success, error ->
                if (!success) SnackbarHelper.show(binding.root, getString(
                    if (error == OwnerKitchenViewModel.ERROR_CONFLICT) R.string.owner_kitchen_status_conflict else R.string.owner_kitchen_update_failed
                ))
            }
        }
        binding.rvKitchenItems.layoutManager = LinearLayoutManager(requireContext())
        binding.rvKitchenItems.adapter = adapter
        binding.layoutStates.btnRetry.setOnClickListener { loadRestaurantId() }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading) UiStateHelper.showLoading(binding.layoutStates.root) else renderItems(rows)
        }
        viewModel.kitchenItems.observe(viewLifecycleOwner) { all ->
            val bookingId = requireArguments().getString(ARG_BOOKING_ID).orEmpty()
            rows = all.filter { it.bookingId == bookingId }
            renderItems(rows)
            if (!completedAndReturned && requireArguments().getBoolean(ARG_OPENED_FROM_ACTIVE) && rows.isNotEmpty() &&
                rows.all { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.SERVED }
            ) {
                completedAndReturned = true
                viewModel.requestDoneTabOnReturn()
                findNavController().navigateUp()
            }
        }
        viewModel.errorMessage.observe(viewLifecycleOwner) { error ->
            if (!error.isNullOrBlank()) {
                showError()
                viewModel.clearError()
            }
        }
        loadRestaurantId()
    }

    private fun renderItems(items: List<KitchenItemDisplay>) {
        if (viewModel.isLoading.value == true || viewModel.errorMessage.value != null) return
        val preOrderItems = items.filter { it.sourceText != OrderRepository.SOURCE_TABLE }
        val tableOrderItems = items.filter { it.sourceText == OrderRepository.SOURCE_TABLE }
        val detailRows = buildList {
            if (preOrderItems.isNotEmpty()) {
                add(KitchenDetailRow.Header(getString(R.string.owner_kitchen_section_preorder)))
                preOrderItems.forEach { add(KitchenDetailRow.Dish(it)) }
            }
            if (tableOrderItems.isNotEmpty()) {
                add(KitchenDetailRow.Header(getString(R.string.owner_kitchen_section_table)))
                tableOrderItems.forEach { add(KitchenDetailRow.Dish(it)) }
            }
        }
        adapter.submitList(detailRows)
        binding.rvKitchenItems.visibility = if (detailRows.isNotEmpty()) View.VISIBLE else View.GONE
        binding.tvEmptyKitchen.visibility = if (detailRows.isEmpty()) View.VISIBLE else View.GONE
        UiStateHelper.hideAll(binding.layoutStates.root)
    }

    private fun loadRestaurantId() {
        UiStateHelper.showLoading(binding.layoutStates.root)
        viewModel.getOwnerRestaurant { result ->
            result.onSuccess { restaurant ->
                if (restaurant.id.isBlank()) showError() else {
                    restaurantId = restaurant.id
                    viewModel.startListening(restaurantId)
                }
            }.onFailure { showError() }
        }
    }

    private fun showError() {
        UiStateHelper.showError(binding.layoutStates.root, getString(R.string.owner_kitchen_load_failed))
        binding.rvKitchenItems.visibility = View.GONE
        binding.tvEmptyKitchen.visibility = View.GONE
        SnackbarHelper.show(binding.root, getString(R.string.owner_kitchen_load_failed))
    }

    override fun onStart() {
        super.onStart()
        if (restaurantId.isNotBlank()) viewModel.startListening(restaurantId)
    }

    override fun onStop() {
        viewModel.stopListening()
        super.onStop()
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val ARG_BOOKING_ID = "bookingId"
        const val ARG_BOOKING_TITLE = "bookingTitle"
        const val ARG_OPENED_FROM_ACTIVE = "openedFromActive"
    }
}
