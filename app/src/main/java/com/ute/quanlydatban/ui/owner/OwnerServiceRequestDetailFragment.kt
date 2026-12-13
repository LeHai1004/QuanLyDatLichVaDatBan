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
import com.ute.quanlydatban.data.model.ServiceRequestStatus
import com.ute.quanlydatban.data.repository.OwnerRepository
import com.ute.quanlydatban.databinding.FragmentOwnerServiceRequestDetailBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.viewmodel.OwnerServiceRequestViewModel

class OwnerServiceRequestDetailFragment : Fragment() {
    private var _binding: FragmentOwnerServiceRequestDetailBinding? = null
    private val binding get() = _binding!!
    private val viewModel by lazy {
        ViewModelProvider(requireActivity(), OwnerServiceRequestViewModel.Factory())[OwnerServiceRequestViewModel::class.java]
    }
    private lateinit var adapter: OwnerServiceRequestAdapter
    private var restaurantId = ""
    private var hasPendingItems = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentOwnerServiceRequestDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.tvTitle.text = requireArguments().getString(ARG_BOOKING_TITLE).orEmpty()
        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        adapter = OwnerServiceRequestAdapter { item ->
            viewModel.markHandled(item.request.id) { success, _ ->
                if (!success) SnackbarHelper.show(binding.root, getString(R.string.owner_service_handle_failed))
            }
        }
        binding.rvRequests.layoutManager = LinearLayoutManager(requireContext())
        binding.rvRequests.adapter = adapter
        binding.layoutStates.btnRetry.setOnClickListener {
            if (restaurantId.isNotBlank()) viewModel.startListening(restaurantId) else loadRestaurantId()
        }

        viewModel.isLoading.observe(viewLifecycleOwner) { loading ->
            if (loading) UiStateHelper.showLoading(binding.layoutStates.root) else UiStateHelper.hideAll(binding.layoutStates.root)
        }
        viewModel.requests.observe(viewLifecycleOwner) { all ->
            val bookingId = requireArguments().getString(ARG_BOOKING_ID).orEmpty()
            val rows = all.filter { it.bookingId == bookingId }
            val pending = rows.filter { it.request.status != ServiceRequestStatus.HANDLED }
            if (pending.isNotEmpty()) hasPendingItems = true
            if (hasPendingItems && pending.isEmpty() && !viewModel.isLoading.value.orFalse()) {
                findNavController().navigateUp()
                hasPendingItems = false
                return@observe
            }
            adapter.submitList(rows)
            val empty = rows.isEmpty()
            binding.tvEmpty.visibility = if (empty && !viewModel.isLoading.value.orFalse()) View.VISIBLE else View.GONE
            binding.rvRequests.visibility = if (empty) View.GONE else View.VISIBLE
        }
        viewModel.errorMessage.observe(viewLifecycleOwner) { message ->
            if (!message.isNullOrBlank()) {
                SnackbarHelper.show(binding.root, getString(R.string.owner_service_requests_load_failed))
                viewModel.clearError()
            }
        }
    }

    private fun loadRestaurantId() {
        OwnerRepository().getOwnerRestaurant { result ->
            result.onSuccess { restaurant ->
                restaurantId = restaurant.id
                viewModel.startListening(restaurantId)
            }.onFailure {
                binding.layoutStates.tvErrorMessage.setText(R.string.owner_service_load_failed)
                UiStateHelper.showError(binding.layoutStates.root, getString(R.string.owner_service_load_failed))
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (restaurantId.isNotBlank()) viewModel.startListening(restaurantId) else loadRestaurantId()
    }

    override fun onStop() {
        viewModel.stopListening()
        super.onStop()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    private fun Boolean?.orFalse() = this ?: false

    companion object {
        const val ARG_BOOKING_ID = "bookingId"
        const val ARG_BOOKING_TITLE = "bookingTitle"
    }
}
