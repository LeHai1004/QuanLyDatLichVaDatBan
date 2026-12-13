package com.ute.quanlydatban.ui.owner

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.databinding.ItemKitchenBinding
import com.ute.quanlydatban.databinding.ItemKitchenSectionHeaderBinding
import com.ute.quanlydatban.viewmodel.KitchenItemDisplay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class KitchenDetailRow {
    data class Header(val title: String) : KitchenDetailRow()
    data class Dish(val item: KitchenItemDisplay) : KitchenDetailRow()
}

class OwnerKitchenAdapter(
    private val onActionClick: (KitchenItemDisplay, OrderItemStatus) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<KitchenDetailRow>()

    fun submitList(list: List<KitchenDetailRow>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is KitchenDetailRow.Header -> VIEW_TYPE_HEADER
        is KitchenDetailRow.Dish -> VIEW_TYPE_DISH
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == VIEW_TYPE_HEADER) {
            HeaderViewHolder(ItemKitchenSectionHeaderBinding.inflate(inflater, parent, false))
        } else {
            OwnerKitchenViewHolder(ItemKitchenBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = items[position]) {
            is KitchenDetailRow.Header -> (holder as HeaderViewHolder).bind(row)
            is KitchenDetailRow.Dish -> (holder as OwnerKitchenViewHolder).bind(row.item)
        }
    }

    override fun getItemCount(): Int = items.size

    class HeaderViewHolder(
        private val binding: ItemKitchenSectionHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(header: KitchenDetailRow.Header) {
            binding.tvSectionTitle.text = header.title
        }
    }

    inner class OwnerKitchenViewHolder(
        private val binding: ItemKitchenBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: KitchenItemDisplay) {
            val context = binding.root.context
            val orderItem = item.orderItem

            binding.tvTableName.visibility = View.GONE
            binding.tvSourceTag.text = context.getString(
                if (item.sourceText == com.ute.quanlydatban.data.repository.OrderRepository.SOURCE_TABLE) R.string.owner_kitchen_source_table
                else R.string.owner_kitchen_source_preorder
            )
            binding.tvDishName.text = orderItem.name
            binding.tvQty.text = context.getString(R.string.owner_kitchen_quantity, orderItem.qty)

            val currentStatus = OrderItemStatus.from(orderItem.status)
            if (item.createdAt <= 0L) {
                binding.tvWaitTime.visibility = View.GONE
            } else {
                val sentTime = SimpleDateFormat(
                    context.getString(R.string.owner_kitchen_item_time_pattern),
                    Locale.getDefault()
                ).format(Date(item.createdAt))
                val sentText = context.getString(R.string.owner_kitchen_item_sent_time_format, sentTime)
                binding.tvWaitTime.visibility = View.VISIBLE
                if (currentStatus == OrderItemStatus.SERVED) {
                    binding.tvWaitTime.text = sentText
                } else {
                    val elapsedMinutes = ((System.currentTimeMillis() - item.createdAt).coerceAtLeast(0L) / 60_000L)
                    val waitPart = when {
                        elapsedMinutes < 60 -> context.getString(R.string.owner_kitchen_minutes, elapsedMinutes)
                        elapsedMinutes < 24 * 60 -> context.getString(R.string.owner_kitchen_hours, elapsedMinutes / 60)
                        else -> ""
                    }
                    binding.tvWaitTime.text = if (waitPart.isBlank()) sentText
                    else context.getString(R.string.owner_booking_meta_format, sentText, waitPart)
                }
            }

            when (currentStatus) {
                OrderItemStatus.WAITING -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_waiting)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_waiting_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_waiting_text))

                    binding.btnAction.visibility = View.VISIBLE
                    binding.btnAction.text = context.getString(R.string.owner_kitchen_btn_start_cooking)
                    binding.btnAction.setOnClickListener {
                        binding.btnAction.isEnabled = false
                        onActionClick(item, OrderItemStatus.COOKING)
                    }
                }
                OrderItemStatus.COOKING -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_cooking)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_cooking_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_cooking_text))

                    binding.btnAction.visibility = View.VISIBLE
                    binding.btnAction.text = context.getString(R.string.owner_kitchen_btn_done)
                    binding.btnAction.setOnClickListener {
                        binding.btnAction.isEnabled = false
                        onActionClick(item, OrderItemStatus.DONE)
                    }
                }
                OrderItemStatus.DONE -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_done)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_done_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_done_text))

                    binding.btnAction.visibility = View.VISIBLE
                    binding.btnAction.text = context.getString(R.string.owner_kitchen_btn_served)
                    binding.btnAction.setOnClickListener {
                        binding.btnAction.isEnabled = false
                        onActionClick(item, OrderItemStatus.SERVED)
                    }
                }
                OrderItemStatus.SERVED -> {
                    binding.tvStatusBadge.text = context.getString(R.string.order_tracking_status_served)
                    binding.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_served_bg))
                    binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.order_status_served_text))

                    binding.btnAction.visibility = View.GONE
                }
            }

            binding.btnAction.isEnabled = true
        }
    }

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_DISH = 1
    }
}
