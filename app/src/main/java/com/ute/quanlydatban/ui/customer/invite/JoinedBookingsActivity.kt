package com.ute.quanlydatban.ui.customer.invite

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.ute.quanlydatban.databinding.ActivityJoinedBookingsBinding
import com.ute.quanlydatban.ui.customer.history.HistoryAdapter
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.HistoryViewModel
import com.ute.quanlydatban.viewmodel.InviteFriendsViewModel

class JoinedBookingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityJoinedBookingsBinding
    private val historyViewModel: HistoryViewModel by viewModels()
    private val inviteViewModel: InviteFriendsViewModel by viewModels { InviteFriendsViewModel.Factory }
    private lateinit var adapter: HistoryAdapter
    private var firstResume = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityJoinedBookingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        adapter = HistoryAdapter(
            onChangeSchedule = {},
            onCancelBooking = {},
            onReview = {},
            onReorder = {},
            onBookingClick = { booking ->
                startActivity(InviteFriendsActivity.newIntent(this, booking.id, booking.restaurantId))
            },
            showActions = false
        )
        binding.rvJoinedBookings.layoutManager = LinearLayoutManager(this)
        binding.rvJoinedBookings.adapter = adapter
        binding.ivBack.setOnClickListener { finish() }
        binding.btnEnterInviteCode.setOnClickListener {
            InviteCodeDialogHelper.show(this, binding.root, inviteViewModel)
        }
        observeViewModel()
        historyViewModel.loadUserBookings()
    }

    override fun onResume() {
        super.onResume()
        if (firstResume) {
            firstResume = false
        } else {
            historyViewModel.loadUserBookings()
        }
    }

    private fun observeViewModel() {
        historyViewModel.joinedBookingsLiveData.observe(this) { bookings ->
            adapter.submitList(bookings)
            val isLoading = historyViewModel.isLoading.value == true
            binding.tvEmptyState.visibility = if (bookings.isEmpty() && !isLoading) View.VISIBLE else View.GONE
        }
        historyViewModel.restaurantsCache.observe(this) { adapter.updateRestaurants(it) }
        historyViewModel.joinedBookingIds.observe(this) { ids ->
            adapter.updateJoinedBookings(ids, historyViewModel.joinedHostNames.value.orEmpty())
        }
        historyViewModel.joinedHostNames.observe(this) { names ->
            adapter.updateJoinedBookings(historyViewModel.joinedBookingIds.value.orEmpty(), names)
        }
        historyViewModel.tablesCache.observe(this) { adapter.updateTables(it) }
        historyViewModel.isLoading.observe(this) { loading ->
            binding.progressLoading.visibility = if (loading && adapter.currentList.isEmpty()) View.VISIBLE else View.GONE
            if (adapter.currentList.isEmpty()) {
                binding.tvEmptyState.visibility = if (loading) View.GONE else View.VISIBLE
            }
        }
        historyViewModel.errorMessage.observe(this) { error ->
            if (!error.isNullOrBlank()) SnackbarHelper.show(binding.root, error)
        }
    }
}
