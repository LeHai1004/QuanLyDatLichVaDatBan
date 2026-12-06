package com.ute.quanlydatban.ui.owner

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.OrderItemStatus
import com.ute.quanlydatban.databinding.ItemKitchenBinding
import com.ute.quanlydatban.viewmodel.KitchenItemDisplay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OwnerKitchenAdapter(
    private val onActionClick: (KitchenItemDisplay, OrderItemStatus) -> Unit
) : RecyclerView.Adapter<OwnerKitchenAdapter.OwnerKitchenViewHolder>() {

    private val items = mutableListOf<KitchenItemDisplay>()

    fun submitList(list: List<KitchenItemDisplay>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OwnerKitchenViewHolder {
        val binding = ItemKitchenBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return OwnerKitchenViewHolder(binding)
    }

    override fun onBindViewHolder(holder: OwnerKitchenViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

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
            if (currentStatus == OrderItemStatus.SERVED || item.createdAt <= 0L) {
                binding.tvWaitTime.visibility = View.GONE
            } else {
                val elapsedMinutes = ((System.currentTimeMillis() - item.createdAt).coerceAtLeast(0L) / 60_000L)
                binding.tvWaitTime.visibility = View.VISIBLE
                binding.tvWaitTime.text = when {
                    elapsedMinutes < 60 -> context.getString(R.string.owner_kitchen_minutes, elapsedMinutes)
                    elapsedMinutes < 24 * 60 -> context.getString(R.string.owner_kitchen_hours, elapsedMinutes / 60)
                    else -> context.getString(
                        R.string.owner_kitchen_sent_at,
                        SimpleDateFormat(context.getString(R.string.owner_kitchen_date_pattern), Locale.getDefault())
                            .format(Date(item.createdAt))
                    )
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
}
