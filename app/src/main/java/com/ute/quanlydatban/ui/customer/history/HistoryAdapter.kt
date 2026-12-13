package com.ute.quanlydatban.ui.customer.history

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.model.DiningTable
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.databinding.ItemHistoryBinding
import com.ute.quanlydatban.util.formatMoney
import com.ute.quanlydatban.util.isBookingOverdue
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private val onChangeSchedule: (Booking) -> Unit,
    private val onCancelBooking: (Booking) -> Unit,
    private val onReview: (Booking) -> Unit,
    private val onReorder: (Booking) -> Unit,
    private val onBookingClick: (Booking) -> Unit,
    private val showActions: Boolean = true
) : ListAdapter<Booking, HistoryAdapter.HistoryViewHolder>(DiffCallback) {

    private var restaurantMap: Map<String, Restaurant> = emptyMap()
    private var joinedBookingIds: Set<String> = emptySet()
    private var joinedHostNames: Map<String, String> = emptyMap()
    private var tablesByBookingId: Map<String, DiningTable> = emptyMap()

    fun updateRestaurants(restaurants: Map<String, Restaurant>) {
        this.restaurantMap = restaurants
        notifyDataSetChanged()
    }

    fun updateJoinedBookings(ids: Set<String>, hostNames: Map<String, String>) {
        joinedBookingIds = ids
        joinedHostNames = hostNames
        notifyDataSetChanged()
    }

    fun updateTables(tables: Map<String, DiningTable>) {
        tablesByBookingId = tables
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemHistoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class HistoryViewHolder(
        private val binding: ItemHistoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(booking: Booking) {
            val context = binding.root.context
            val isJoinedBooking = booking.id in joinedBookingIds

            // Tên nhà hàng
            val restaurant = restaurantMap[booking.restaurantId]
            binding.tvRestaurantName.text = restaurant?.name ?: context.getString(
                R.string.booking_change_label_restaurant
            )

            // Trạng thái đơn đặt bàn
            val status = BookingStatus.from(booking.status)
            val isOverdue = (status == BookingStatus.PENDING || status == BookingStatus.WAITING) &&
                isBookingOverdue(booking)
            bindStatusBadge(status, isOverdue)

            // Ngày và giờ
            val timeText = if (booking.time.isNotBlank()) booking.time else "--:--"
            val dateText = if (booking.date.isNotBlank()) booking.date else "--/--/----"
            binding.tvBookingDateTime.text = "$dateText · $timeText"

            // Số khách
            binding.tvBookingGuests.text = context.getString(R.string.history_guests_format, booking.guests)

            // Bàn
            val table = tablesByBookingId[booking.id]
            if (table == null || table.name.isBlank()) {
                binding.tvBookingTable.visibility = View.GONE
                binding.ivTableLocation.visibility = View.GONE
                binding.tvTableSeparator.visibility = View.GONE
            } else {
                val location = when (table.type.lowercase()) {
                    "room" -> context.getString(
                        R.string.invite_room_name_format,
                        table.name.removePrefix(context.getString(R.string.invite_room_prefix)).trimStart()
                    )
                    else -> context.getString(
                        R.string.invite_table_name_format,
                        table.name.removePrefix(context.getString(R.string.invite_table_prefix)).trimStart()
                    )
                }
                binding.tvBookingTable.text = context.getString(
                    R.string.invite_booking_location_format, location, table.floor
                )
                binding.tvBookingTable.visibility = View.VISIBLE
                binding.ivTableLocation.visibility = View.VISIBLE
                binding.tvTableSeparator.visibility = View.VISIBLE
            }
            binding.tvCreatedAt.text = context.getString(
                R.string.history_created_at_format,
                SimpleDateFormat(context.getString(R.string.history_timestamp_pattern), Locale.getDefault())
                    .format(Date(booking.createdAt))
            )
            binding.tvCreatedAt.visibility = if (booking.createdAt > 0L) View.VISIBLE else View.GONE
            if (isJoinedBooking) {
                val hostName = joinedHostNames[booking.id].orEmpty()
                binding.tvJoinedWith.text = if (hostName.isBlank()) {
                    context.getString(R.string.history_joined_with)
                } else {
                    context.getString(R.string.history_joined_with_host_format, hostName)
                }
                binding.tvJoinedWith.visibility = View.VISIBLE
            } else {
                binding.tvJoinedWith.visibility = View.GONE
            }

            // Tiền cọc
            val depositText = formatMoney(booking.depositAmount)
            binding.tvDepositAmount.text = context.getString(R.string.history_deposit_label, depositText)

            // Cấu hình các nút thao tác theo trạng thái
            if (isOverdue) {
                binding.llUpcomingActions.visibility = View.GONE
                binding.btnReview.visibility = View.GONE
                binding.btnReorder.visibility = View.VISIBLE
            } else {
                when (status) {
                    BookingStatus.PENDING,
                    BookingStatus.WAITING,
                    BookingStatus.CONFIRMED -> {
                        binding.llUpcomingActions.visibility = if (isJoinedBooking) View.GONE else View.VISIBLE
                        binding.btnReview.visibility = View.GONE
                        binding.btnReorder.visibility = View.GONE
                    }
                    BookingStatus.CHECKED_IN,
                    BookingStatus.SERVING -> {
                        binding.llUpcomingActions.visibility = View.GONE
                        binding.btnReview.visibility = View.GONE
                        binding.btnReorder.visibility = View.GONE
                    }
                    BookingStatus.PAID -> {
                        binding.llUpcomingActions.visibility = View.GONE
                        binding.btnReview.visibility = View.VISIBLE
                        binding.btnReorder.visibility = View.GONE
                    }
                    BookingStatus.COMPLETED,
                    BookingStatus.CANCELLED,
                    BookingStatus.REJECTED,
                    BookingStatus.EXPIRED,
                    BookingStatus.NO_SHOW -> {
                        binding.llUpcomingActions.visibility = View.GONE
                        binding.btnReview.visibility = View.GONE
                        binding.btnReorder.visibility = View.VISIBLE
                    }
                }
            }

            if (!showActions) {
                binding.llUpcomingActions.visibility = View.GONE
                binding.btnReview.visibility = View.GONE
                binding.btnReorder.visibility = View.GONE
            }

            // Gán sự kiện click
            binding.root.setOnClickListener { onBookingClick(booking) }
            binding.btnChangeSchedule.setOnClickListener { onChangeSchedule(booking) }
            binding.btnCancelBooking.setOnClickListener { onCancelBooking(booking) }
            binding.btnReview.setOnClickListener { onReview(booking) }
            binding.btnReorder.setOnClickListener { onReorder(booking) }
        }

        private fun bindStatusBadge(status: BookingStatus, isOverdue: Boolean) {
            val context = binding.root.context
            if (isOverdue) {
                binding.tvBookingStatus.text = context.getString(R.string.history_status_overdue)
                binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_cancelled)
                binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_cancelled_text))
                return
            }
            when (status) {
                BookingStatus.PENDING -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_pending)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_confirmed)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_confirmed_text))
                }
                BookingStatus.WAITING -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_waiting)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_confirmed)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_confirmed_text))
                }
                BookingStatus.CONFIRMED -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_confirmed)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_confirmed)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_confirmed_text))
                }
                BookingStatus.CHECKED_IN -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_checked_in)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_serving)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_serving_text))
                }
                BookingStatus.SERVING -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_serving)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_serving)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_serving_text))
                }
                BookingStatus.PAID -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_paid)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_completed)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_completed_text))
                }
                BookingStatus.COMPLETED -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_completed)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_completed)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_completed_text))
                }
                BookingStatus.CANCELLED -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_cancelled)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_cancelled)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_cancelled_text))
                }
                BookingStatus.REJECTED -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_rejected)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_cancelled)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_cancelled_text))
                }
                BookingStatus.EXPIRED -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_expired)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_cancelled)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_cancelled_text))
                }
                BookingStatus.NO_SHOW -> {
                    binding.tvBookingStatus.text = context.getString(R.string.history_status_no_show)
                    binding.tvBookingStatus.setBackgroundResource(R.drawable.bg_history_status_cancelled)
                    binding.tvBookingStatus.setTextColor(ContextCompat.getColor(context, R.color.history_status_cancelled_text))
                }
            }
        }
    }

    object DiffCallback : DiffUtil.ItemCallback<Booking>() {
        override fun areItemsTheSame(oldItem: Booking, newItem: Booking): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: Booking, newItem: Booking): Boolean =
            oldItem == newItem
    }
}
