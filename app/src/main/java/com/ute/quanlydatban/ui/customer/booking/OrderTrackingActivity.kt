package com.ute.quanlydatban.ui.customer.booking

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.databinding.ActivityOrderTrackingBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.util.UiStateHelper
import com.ute.quanlydatban.util.formatMoney
import com.ute.quanlydatban.viewmodel.OrderTrackingItem
import com.ute.quanlydatban.viewmodel.OrderTrackingViewModel

class OrderTrackingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOrderTrackingBinding

    private val viewModel by lazy {
        ViewModelProvider(this, OrderTrackingViewModel.Factory())[OrderTrackingViewModel::class.java]
    }

    private lateinit var adapter: OrderTrackingAdapter

    private var bookingId: String = ""
    private var restaurantId: String = ""
    private var selectedFilter: FilterType = FilterType.ALL

    private enum class FilterType {
        ALL, ACTIVE, DONE, SERVED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityOrderTrackingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        initIntentData()
        setupUI()
        observeViewModel()
    }

    private fun initIntentData() {
        bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        restaurantId = intent.getStringExtra(EXTRA_RESTAURANT_ID).orEmpty()

        if (bookingId.isEmpty()) {
            SnackbarHelper.show(binding.root, getString(R.string.order_tracking_missing_booking))
        }
    }

    private fun setupUI() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        adapter = OrderTrackingAdapter()
        binding.rvOrderTracking.layoutManager = LinearLayoutManager(this)
        binding.rvOrderTracking.adapter = adapter

        binding.chipFilterAll.setOnClickListener { selectFilter(FilterType.ALL) }
        binding.chipFilterActive.setOnClickListener { selectFilter(FilterType.ACTIVE) }
        binding.chipFilterDone.setOnClickListener { selectFilter(FilterType.DONE) }
        binding.chipFilterServed.setOnClickListener { selectFilter(FilterType.SERVED) }
        updateFilterChipsUI()

        binding.btnOrderMore.setOnClickListener {
            if (bookingId.isBlank() || restaurantId.isBlank()) return@setOnClickListener
            startActivity(Intent(this, TableOrderActivity::class.java).apply {
                putExtra(TableOrderActivity.EXTRA_BOOKING_ID, bookingId)
                putExtra(TableOrderActivity.EXTRA_RESTAURANT_ID, restaurantId)
            })
        }

        binding.btnCallStaff.setOnClickListener {
            val bottomSheet = CustomerServiceRequestBottomSheet.newInstance(bookingId, restaurantId)
            bottomSheet.show(supportFragmentManager, "SERVICE_REQUEST_BOTTOM_SHEET")
        }

        binding.layoutStates.btnRetry.setOnClickListener {
            viewModel.startListening(bookingId)
        }
    }

    private fun selectFilter(filter: FilterType) {
        selectedFilter = filter
        updateFilterChipsUI()
        renderOrderItems(viewModel.orderItems.value.orEmpty())
    }

    private fun updateFilterChipsUI() {
        val chips = listOf(
            binding.chipFilterAll to FilterType.ALL,
            binding.chipFilterActive to FilterType.ACTIVE,
            binding.chipFilterDone to FilterType.DONE,
            binding.chipFilterServed to FilterType.SERVED
        )
        chips.forEach { (view, type) ->
            styleChip(view, type == selectedFilter)
        }
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        chip.setBackgroundResource(
            if (selected) R.drawable.bg_booking_chip_selected else R.drawable.bg_booking_chip_normal
        )
        chip.setTextColor(
            ContextCompat.getColor(
                this,
                if (selected) R.color.booktable_surface else R.color.booktable_dark
            )
        )
        chip.setTypeface(chip.typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
    }

    private fun checkNetworkStatus() {
        val hasNetwork = isNetworkAvailable()
        binding.tvOfflineBanner.visibility = if (hasNetwork) View.GONE else View.VISIBLE
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val capabilities = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun observeViewModel() {
        viewModel.isLoading.observe(this) { loading ->
            if (loading) {
                UiStateHelper.showLoading(binding.layoutStates.root)
            } else {
                UiStateHelper.hideAll(binding.layoutStates.root)
                renderOrderItems(viewModel.orderItems.value.orEmpty())
            }
        }

        viewModel.tableInfo.observe(this) { info ->
            if (info != null && info.tableName.isNotBlank()) {
                binding.tvTableSummary.text = getString(
                    R.string.active_bookings_table_format,
                    info.tableName,
                    info.floor
                )
                binding.tvTableSummary.visibility = View.VISIBLE
            }
        }

        viewModel.isPaid.observe(this) { paid ->
            binding.tvPaidNotice.visibility = if (paid) View.VISIBLE else View.GONE
            binding.llActionButtons.visibility = if (paid) View.GONE else View.VISIBLE
        }

        viewModel.isServiceCompleted.observe(this) { completed ->
            binding.tvProgressTitle.text = getString(
                if (completed) R.string.order_tracking_service_completed
                else R.string.order_tracking_service_in_progress
            )
        }

        viewModel.orderItems.observe(this) { items ->
            checkNetworkStatus()
            renderOrderItems(items)
        }

        viewModel.errorMessage.observe(this) { err ->
            if (!err.isNullOrBlank()) {
                checkNetworkStatus()
                val message = getString(R.string.order_tracking_load_failed)
                SnackbarHelper.show(binding.root, message) {
                    viewModel.startListening(bookingId)
                }
                viewModel.clearError()
            }
        }
    }

    private fun renderOrderItems(items: List<OrderTrackingItem>) {
        if (viewModel.isLoading.value == true) return
        UiStateHelper.hideAll(binding.layoutStates.root)

        val waitingCount = items.count { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.WAITING }
        val cookingCount = items.count { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.COOKING }
        val doneCount = items.count { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.DONE }
        val servedCount = items.count { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.SERVED }

        val countParts = buildList {
            if (waitingCount > 0) add(getString(R.string.order_tracking_count_waiting, waitingCount))
            if (cookingCount > 0) add(getString(R.string.order_tracking_count_cooking, cookingCount))
            if (doneCount > 0) add(getString(R.string.order_tracking_count_done, doneCount))
            if (servedCount > 0) add(getString(R.string.order_tracking_count_served, servedCount))
        }
        binding.tvStatusCounts.text = if (countParts.isNotEmpty()) {
            countParts.joinToString(" · ")
        } else {
            getString(R.string.order_tracking_subtitle)
        }

        val subtotal = items.sumOf { it.orderItem.unitPrice * it.orderItem.qty }
        if (items.isNotEmpty()) {
            binding.tvSubtotal.visibility = View.VISIBLE
            binding.tvSubtotal.text = getString(R.string.order_tracking_subtotal_format, formatMoney(subtotal))
        } else {
            binding.tvSubtotal.visibility = View.GONE
        }

        val filtered = when (selectedFilter) {
            FilterType.ALL -> items
            FilterType.ACTIVE -> items.filter {
                val st = OrderItemStatus.from(it.orderItem.status)
                st == OrderItemStatus.WAITING || st == OrderItemStatus.COOKING
            }
            FilterType.DONE -> items.filter { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.DONE }
            FilterType.SERVED -> items.filter { OrderItemStatus.from(it.orderItem.status) == OrderItemStatus.SERVED }
        }

        val groupOrder = listOf(
            OrderItemStatus.COOKING to R.string.order_tracking_status_cooking,
            OrderItemStatus.WAITING to R.string.order_tracking_status_waiting,
            OrderItemStatus.DONE to R.string.order_tracking_status_done,
            OrderItemStatus.SERVED to R.string.order_tracking_status_served
        )

        val rows = buildList {
            groupOrder.forEach { (status, titleRes) ->
                val groupItems = filtered
                    .filter { OrderItemStatus.from(it.orderItem.status) == status }
                    .sortedByDescending { it.createdAt.takeIf { t -> t > 0L } ?: Long.MIN_VALUE }
                if (groupItems.isNotEmpty()) {
                    add(OrderTrackingRow.Header(getString(titleRes)))
                    groupItems.forEach { add(OrderTrackingRow.Dish(it)) }
                }
            }
        }

        adapter.submitList(rows)
        val isEmpty = rows.isEmpty()
        binding.rvOrderTracking.visibility = if (isEmpty) View.GONE else View.VISIBLE
        binding.tvEmptyDishes.visibility = if (isEmpty) View.VISIBLE else View.GONE
    }

    override fun onStart() {
        super.onStart()
        checkNetworkStatus()
        if (bookingId.isNotBlank()) {
            viewModel.startListening(bookingId)
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.stopListening()
    }

    companion object {
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
    }
}
