package com.ute.quanlydatban.ui.owner

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.ServiceRequestStatus
import com.ute.quanlydatban.data.model.ServiceRequestType
import com.ute.quanlydatban.databinding.ItemServiceRequestBinding
import com.ute.quanlydatban.viewmodel.OwnerServiceRequestDisplay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class OwnerServiceRequestAdapter(
    private val onHandledClick: (OwnerServiceRequestDisplay) -> Unit
) : RecyclerView.Adapter<OwnerServiceRequestAdapter.OwnerServiceRequestViewHolder>() {

    private val items = mutableListOf<OwnerServiceRequestDisplay>()

    fun submitList(list: List<OwnerServiceRequestDisplay>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OwnerServiceRequestViewHolder {
        val binding = ItemServiceRequestBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return OwnerServiceRequestViewHolder(binding)
    }

    override fun onBindViewHolder(holder: OwnerServiceRequestViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class OwnerServiceRequestViewHolder(
        private val binding: ItemServiceRequestBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: OwnerServiceRequestDisplay) {
            val context = binding.root.context
            val req = item.request

            val tableName = item.tableName.ifEmpty { context.getString(R.string.owner_service_table_fallback) }
            binding.tvTableName.text = item.floor?.let { floor ->
                context.getString(R.string.owner_service_table_title_format, tableName, floor)
            } ?: tableName
            val ageMinutes = ((System.currentTimeMillis() - req.createdAt).coerceAtLeast(0L)) / 60_000L
            binding.tvSentAt.text = context.getString(
                R.string.owner_service_sent_at_format,
                SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(req.createdAt))
            )
            binding.tvWaitingTime.text = when {
                ageMinutes >= 24 * 60 -> context.getString(
                    R.string.service_request_time_sent_format,
                    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(req.createdAt))
                )
                ageMinutes >= 60 -> context.getString(R.string.service_request_time_hours_format, ageMinutes / 60)
                else -> context.getString(R.string.service_request_time_minutes_format, ageMinutes)
            }

            binding.tvType.text = when (req.type) {
                ServiceRequestType.WATER -> context.getString(R.string.service_request_btn_water)
                ServiceRequestType.BILL -> context.getString(R.string.service_request_btn_bill)
                else -> context.getString(R.string.service_request_btn_call_staff)
            }

            if (req.status == ServiceRequestStatus.HANDLED) {
                binding.tvWaitingTime.visibility = View.GONE
                binding.tvStatus.text = context.getString(R.string.service_request_status_handled)
                binding.tvStatus.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_served_bg))
                binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.order_status_served_text))
                binding.btnHandled.visibility = View.GONE
            } else {
                binding.tvWaitingTime.visibility = View.VISIBLE
                binding.tvStatus.text = context.getString(R.string.service_request_status_pending)
                binding.tvStatus.setBackgroundColor(ContextCompat.getColor(context, R.color.order_status_cooking_bg))
                binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.order_status_cooking_text))

                binding.btnHandled.visibility = View.VISIBLE
                binding.btnHandled.isEnabled = true
                binding.btnHandled.setOnClickListener {
                    binding.btnHandled.isEnabled = false
                    onHandledClick(item)
                }
            }
        }
    }
}
