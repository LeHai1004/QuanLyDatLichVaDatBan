package com.ute.quanlydatban.ui.customer.invite

import android.view.LayoutInflater
import android.view.ViewGroup
import android.content.res.ColorStateList
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.MenuItem
import com.ute.quanlydatban.databinding.ItemInviteMenuBinding
import com.ute.quanlydatban.util.formatMoney

class InviteMenuAdapter(
    private val onSelectionChanged: (Long, Long) -> Unit
) : ListAdapter<MenuItem, InviteMenuAdapter.MenuViewHolder>(DiffCallback) {

    private val quantities = mutableMapOf<String, Long>()

    fun selectedItems(): List<Pair<MenuItem, Long>> = currentList.mapNotNull { item ->
        quantities[item.id]?.takeIf { it > 0L }?.let { item to it }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MenuViewHolder {
        return MenuViewHolder(ItemInviteMenuBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: MenuViewHolder, position: Int) = holder.bind(getItem(position))

    inner class MenuViewHolder(private val binding: ItemInviteMenuBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MenuItem) {
            binding.tvDishName.text = item.name
            binding.tvDishPrice.text = formatMoney(item.price)
            renderQuantity(item)
            binding.btnDecrease.setOnClickListener {
                val next = ((quantities[item.id] ?: 0L) - 1L).coerceAtLeast(0L)
                if (next == 0L) quantities.remove(item.id) else quantities[item.id] = next
                renderQuantity(item)
                notifySelectionChanged()
            }
            binding.btnIncrease.setOnClickListener {
                quantities[item.id] = (quantities[item.id] ?: 0L) + 1L
                renderQuantity(item)
                notifySelectionChanged()
            }
        }

        private fun renderQuantity(item: MenuItem) {
            val quantity = quantities[item.id] ?: 0L
            binding.tvQuantity.text = quantity.toString()
            binding.btnDecrease.isEnabled = quantity > 0L
            val decreaseColor = if (quantity > 0L) R.color.booktable_orange else R.color.invite_menu_decrease_disabled
            binding.btnDecreaseBackground.backgroundTintList = ColorStateList.valueOf(
                androidx.core.content.ContextCompat.getColor(binding.root.context, decreaseColor)
            )
            val decreaseAlpha = if (quantity > 0L) 1f else 0.65f
            binding.btnDecreaseBackground.alpha = decreaseAlpha
            binding.btnDecreaseIcon.alpha = decreaseAlpha
        }
    }

    private fun notifySelectionChanged() {
        val selected = selectedItems()
        onSelectionChanged(
            selected.sumOf { it.second },
            selected.sumOf { (item, quantity) -> item.price * quantity }
        )
    }

    private companion object DiffCallback : DiffUtil.ItemCallback<MenuItem>() {
        override fun areItemsTheSame(oldItem: MenuItem, newItem: MenuItem) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: MenuItem, newItem: MenuItem) = oldItem == newItem
    }
}
