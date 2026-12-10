package com.ute.quanlydatban.ui.customer.booking

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.data.repository.OrderRepository
import com.ute.quanlydatban.databinding.ItemOrderTrackingBinding
import com.ute.quanlydatban.databinding.ItemOrderTrackingHeaderBinding
import com.ute.quanlydatban.util.formatMoney
import com.ute.quanlydatban.viewmodel.OrderTrackingItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class OrderTrackingRow {
    data class Header(val title: String) : OrderTrackingRow()
    data class Dish(val item: OrderTrackingItem) : OrderTrackingRow()
}

class OrderTrackingAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<OrderTrackingRow>()

    fun submitList(list: List<OrderTrackingRow>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is OrderTrackingRow.Header -> VIEW_TYPE_HEADER
        is OrderTrackingRow.Dish -> VIEW_TYPE_DISH
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            HeaderViewHolder(ItemOrderTrackingHeaderBinding.inflate(inflater, parent, false))
        } else {
            OrderTrackingViewHolder(ItemOrderTrackingBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = items[position]) {
            is OrderTrackingRow.Header -> (holder as HeaderViewHolder).bind(row)
            is OrderTrackingRow.Dish -> (holder as OrderTrackingViewHolder).bind(row.item)
        }
    }

    override fun getItemCount(): Int = items.size

    class HeaderViewHolder(
        private val binding: ItemOrderTrackingHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: OrderTrackingRow.Header) {
            binding.tvSectionTitle.text = row.title
        }
    }

    inner class OrderTrackingViewHolder(
        private val binding: ItemOrderTrackingBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(trackingItem: OrderTrackingItem) {
            val item = trackingItem.orderItem
            val context = binding.root.context
            binding.tvDishName.text = item.name

            val totalPrice = item.unitPrice * item.qty
            binding.tvQtyPrice.text = context.getString(
                R.string.order_tracking_qty_price_format,
                item.qty,
                formatMoney(totalPrice)
            )

            binding.tvSourceTag.text = context.getString(
                if (item.source == OrderRepository.SOURCE_TABLE) R.string.owner_kitchen_source_table
                else R.string.owner_kitchen_source_preorder
            )

            if (trackingItem.createdAt > 0L) {
                binding.tvSentTime.visibility = View.VISIBLE
                binding.tvSentTime.text = SimpleDateFormat(
                    context.getString(R.string.owner_kitchen_item_time_pattern),
                    Locale.getDefault()
                ).format(Date(trackingItem.createdAt))
            } else {
                binding.tvSentTime.visibility = View.GONE
            }

            val status = OrderItemStatus.from(item.status)
            binding.root.alpha = if (status == OrderItemStatus.SERVED) SERVED_ALPHA else DEFAULT_ALPHA
            when (status) {
                OrderItemStatus.WAITING -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_waiting)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_waiting_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_waiting_text))
                }
                OrderItemStatus.COOKING -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_cooking)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_cooking_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_cooking_text))
                }
                OrderItemStatus.DONE -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_done)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_ready_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_ready_text))
                }
                OrderItemStatus.SERVED -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_served)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_served_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_served_text))
                }
            }
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_DISH = 1
        private const val SERVED_ALPHA = 0.65f
        private const val DEFAULT_ALPHA = 1.0f
    }
}
