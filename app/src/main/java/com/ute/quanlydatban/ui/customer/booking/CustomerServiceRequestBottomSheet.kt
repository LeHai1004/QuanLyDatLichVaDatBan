package com.ute.quanlydatban.ui.customer.booking

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.snackbar.Snackbar
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.ServiceRequestStatus
import com.ute.quanlydatban.data.model.ServiceRequestType
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.databinding.DialogServiceRequestBinding
import com.ute.quanlydatban.viewmodel.CustomerServiceRequestViewModel
import com.ute.quanlydatban.viewmodel.CustomerServiceRequestResult

class CustomerServiceRequestBottomSheet : BottomSheetDialogFragment() {

    private var _binding: DialogServiceRequestBinding? = null
    private val binding get() = _binding!!

    private val viewModel by lazy {
        ViewModelProvider(this, CustomerServiceRequestViewModel.Factory())[CustomerServiceRequestViewModel::class.java]
    }

    private lateinit var adapter: CustomerServiceRequestAdapter

    private var bookingId: String = ""
    private var restaurantId: String = ""
    private var currentBooking: Booking? = null
    private val sendingTypes = mutableSetOf<String>()
    private val pendingTypes = mutableSetOf<String>()
    private var activeSnackbar: Snackbar? = null
    private var bookingReady = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogServiceRequestBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initArgs()
        setupUI()
        observeViewModel()
        loadBookingDetails()
    }

    private fun initArgs() {
        bookingId = arguments?.getString(ARG_BOOKING_ID).orEmpty()
        restaurantId = arguments?.getString(ARG_RESTAURANT_ID).orEmpty()
    }

    private fun loadBookingDetails() {
        if (bookingId.isBlank()) return
        BookingRepository().get(bookingId) { result ->
            result.onSuccess { booking ->
                if (booking != null && booking.id == bookingId &&
                    booking.restaurantId == restaurantId && booking.tableId.isNotBlank()
                ) {
                    currentBooking = booking
                    bookingReady = true
                    renderAllButtons()
                } else {
                    showSnackbar(getString(R.string.service_request_error_booking_not_ready))
                }
            }.onFailure { error ->
                android.util.Log.e("ServiceRequestSheet", "Không tải được booking $bookingId", error)
                showSnackbar(getString(R.string.service_request_error_booking_not_ready))
            }
        }
    }

    private fun setupUI() {
        adapter = CustomerServiceRequestAdapter()
        binding.rvCustomerRequests.layoutManager = LinearLayoutManager(requireContext())
        binding.rvCustomerRequests.adapter = adapter

        binding.btnRequestCall.setOnClickListener {
            sendRequest(ServiceRequestType.SERVICE, binding.btnRequestCall)
        }

        binding.btnRequestWater.setOnClickListener {
            sendRequest(ServiceRequestType.WATER, binding.btnRequestWater)
        }

        binding.btnRequestBill.setOnClickListener {
            sendRequest(ServiceRequestType.BILL, binding.btnRequestBill)
        }
        renderAllButtons()
    }

    private fun sendRequest(type: String, button: com.google.android.material.button.MaterialButton) {
        if (type in sendingTypes) return
        if (type in pendingTypes) {
            showSnackbar(getString(R.string.service_request_error_duplicate_short))
            return
        }
        val booking = currentBooking
        if (!bookingReady || booking == null || booking.tableId.isBlank() || booking.restaurantId.isBlank()) {
            showSnackbar(getString(R.string.service_request_error_booking_not_ready))
            return
        }
        sendingTypes += type
        renderButton(button, subtextFor(type), type)
        viewModel.sendRequest(booking, type)
    }

    private fun observeViewModel() {
        viewModel.requests.observe(viewLifecycleOwner) { list ->
            adapter.submitList(list)

            pendingTypes.clear()
            pendingTypes.addAll(list.filter { it.status == ServiceRequestStatus.PENDING }.map { it.type })
            renderAllButtons()
        }

        viewModel.requestResult.observe(viewLifecycleOwner) { result ->
            if (result != null) {
                sendingTypes.remove(result.type)
                if (result.succeeded) pendingTypes.add(result.type)
                renderButton(buttonFor(result.type), subtextFor(result.type), result.type)
                showSnackbar(getString(result.messageRes))
                viewModel.clearRequestResult()
            }
        }
    }

    private fun renderButton(
        button: com.google.android.material.button.MaterialButton,
        subtext: View,
        type: String
    ) {
        val isPending = type in pendingTypes
        val isSending = type in sendingTypes
        button.isEnabled = bookingReady && !isSending && !isPending
        button.alpha = if (button.isEnabled) 1.0f else 0.5f
        button.text = when (type) {
            ServiceRequestType.WATER -> getString(R.string.service_request_btn_water)
            ServiceRequestType.BILL -> getString(R.string.service_request_btn_bill)
            else -> getString(R.string.service_request_btn_call_staff)
        }
        subtext.visibility = if (isPending) View.VISIBLE else View.GONE
    }

    private fun renderAllButtons() {
        renderButton(binding.btnRequestCall, binding.tvCallSubtext, ServiceRequestType.SERVICE)
        renderButton(binding.btnRequestWater, binding.tvWaterSubtext, ServiceRequestType.WATER)
        renderButton(binding.btnRequestBill, binding.tvBillSubtext, ServiceRequestType.BILL)
    }

    private fun subtextFor(type: String): View = when (type) {
        ServiceRequestType.WATER -> binding.tvWaterSubtext
        ServiceRequestType.BILL -> binding.tvBillSubtext
        else -> binding.tvCallSubtext
    }

    private fun buttonFor(type: String): com.google.android.material.button.MaterialButton = when (type) {
        ServiceRequestType.WATER -> binding.btnRequestWater
        ServiceRequestType.BILL -> binding.btnRequestBill
        else -> binding.btnRequestCall
    }

    private fun showSnackbar(message: String) {
        activeSnackbar?.dismiss()
        activeSnackbar = Snackbar.make(binding.root, message, Snackbar.LENGTH_SHORT).also { it.show() }
    }

    override fun onStart() {
        super.onStart()
        if (bookingId.isNotBlank()) {
            viewModel.startListening(bookingId)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopListening()
    }

    override fun onDestroyView() {
        activeSnackbar?.dismiss()
        activeSnackbar = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_BOOKING_ID = "arg_booking_id"
        private const val ARG_RESTAURANT_ID = "arg_restaurant_id"

        fun newInstance(bookingId: String, restaurantId: String): CustomerServiceRequestBottomSheet {
            return CustomerServiceRequestBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_BOOKING_ID, bookingId)
                    putString(ARG_RESTAURANT_ID, restaurantId)
                }
            }
        }
    }
}
