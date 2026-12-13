package com.ute.quanlydatban.ui.customer.voucher

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.UserVoucher
import com.ute.quanlydatban.data.model.Voucher
import com.ute.quanlydatban.data.model.VoucherType
import com.ute.quanlydatban.databinding.ItemVoucherBinding
import com.ute.quanlydatban.util.formatMoney
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class VoucherAdapter(
    private val onUseClick: (Voucher) -> Unit,
    private val readOnly: Boolean = false,
    private val totalBill: Long = 0L,
    private val selectable: Boolean = true
) : RecyclerView.Adapter<VoucherAdapter.VoucherViewHolder>() {

    private val items = mutableListOf<Pair<Voucher, UserVoucher?>>()

    fun submitList(list: List<Pair<Voucher, UserVoucher?>>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VoucherViewHolder {
        val binding = ItemVoucherBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return VoucherViewHolder(binding)
    }

    override fun onBindViewHolder(holder: VoucherViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class VoucherViewHolder(
        private val binding: ItemVoucherBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(pair: Pair<Voucher, UserVoucher?>) {
            val (voucher, userVoucher) = pair
            val context = binding.root.context
            val now = System.currentTimeMillis()
            val isExpired = !voucher.active || (voucher.expiry in 1..<now)
            val isUsed = userVoucher?.used == true
            val unavailable = isExpired || isUsed
            binding.cardVoucher.alpha = if (unavailable) 0.55f else 1f
            binding.btnUseVoucher.setOnClickListener(null)
            binding.btnUseVoucher.visibility = if (readOnly || unavailable || !selectable) {
                android.view.View.GONE
            } else {
                android.view.View.VISIBLE
            }

            binding.tvCode.text = voucher.code

            binding.tvValue.text = if (voucher.type == VoucherType.PERCENT) {
                "Giảm ${voucher.value}%"
            } else {
                "Giảm ${formatMoney(voucher.value)}"
            }

            val minOrderStr = if (voucher.minOrder > 0) {
                context.getString(R.string.voucher_min_order_format, formatMoney(voucher.minOrder))
            } else {
                "Mọi đơn hàng"
            }
            val maxDiscountStr = if (voucher.type == VoucherType.PERCENT && voucher.maxDiscount > 0) {
                " · " + context.getString(R.string.voucher_max_discount_format, formatMoney(voucher.maxDiscount))
            } else ""

            val belowMinimum = selectable && !readOnly && !unavailable &&
                voucher.minOrder > 0L && totalBill < voucher.minOrder
            binding.tvCondition.text = if (belowMinimum) {
                context.getString(R.string.voucher_need_order_format, formatMoney(voucher.minOrder))
            } else {
                "$minOrderStr$maxDiscountStr"
            }

            val dateStr = if (voucher.expiry > 0) {
                SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(voucher.expiry))
            } else "31/12/2026"

            val daysRemaining = if (voucher.expiry > now) {
                ((voucher.expiry - now + 86_400_000L - 1L) / 86_400_000L).toInt()
            } else 0
            val expiryText = context.getString(R.string.voucher_expiry_format, dateStr)
            binding.tvExpiry.text = if (!isExpired && daysRemaining < 7) {
                context.getString(R.string.voucher_expiry_remaining_format, expiryText, daysRemaining)
            } else {
                expiryText
            }

            when {
                isUsed -> {
                    binding.tvStatus.setText(R.string.voucher_status_used)
                    binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.voucher_disabled_text))
                    binding.btnUseVoucher.isEnabled = false
                    binding.btnUseVoucher.text = context.getString(R.string.voucher_status_used)
                    binding.btnUseVoucher.setBackgroundColor(
                        ContextCompat.getColor(context, R.color.voucher_disabled_bg)
                    )
                    binding.btnUseVoucher.setTextColor(
                        ContextCompat.getColor(context, R.color.voucher_disabled_text)
                    )
                }
                isExpired -> {
                    binding.tvStatus.setText(R.string.voucher_status_expired)
                    binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.voucher_disabled_text))
                    binding.btnUseVoucher.isEnabled = false
                    binding.btnUseVoucher.text = context.getString(R.string.voucher_status_expired)
                    binding.btnUseVoucher.setBackgroundColor(
                        ContextCompat.getColor(context, R.color.voucher_disabled_bg)
                    )
                    binding.btnUseVoucher.setTextColor(
                        ContextCompat.getColor(context, R.color.voucher_disabled_text)
                    )
                }
                else -> {
                    binding.tvStatus.setText(R.string.voucher_status_available)
                    binding.tvStatus.setTextColor(ContextCompat.getColor(context, R.color.booking_success_green))
                    binding.btnUseVoucher.isEnabled = true
                    binding.btnUseVoucher.text = context.getString(R.string.voucher_btn_use_now)
                    binding.btnUseVoucher.setBackgroundColor(
                        ContextCompat.getColor(context, R.color.booktable_orange)
                    )
                    binding.btnUseVoucher.setTextColor(
                        ContextCompat.getColor(context, R.color.booktable_surface)
                    )
                    binding.btnUseVoucher.isEnabled = !belowMinimum
                    binding.btnUseVoucher.setOnClickListener {
                        if (!belowMinimum) onUseClick(voucher)
                    }
                }
            }
        }
    }
}
