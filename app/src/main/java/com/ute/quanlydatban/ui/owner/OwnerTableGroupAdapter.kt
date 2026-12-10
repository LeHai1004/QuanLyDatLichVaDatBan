package com.ute.quanlydatban.ui.owner

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.ute.quanlydatban.databinding.ItemOwnerTableGroupBinding

data class OwnerTableGroupRow(
    val bookingId: String,
    val tableId: String,
    val title: String,
    val subtitle: String = "",
    val summary: String,
    val waitText: String,
    val count: Int
)

class OwnerTableGroupAdapter(
    private val onClick: (OwnerTableGroupRow) -> Unit
) : RecyclerView.Adapter<OwnerTableGroupAdapter.GroupHolder>() {
    private val rows = mutableListOf<OwnerTableGroupRow>()

    fun submitList(list: List<OwnerTableGroupRow>) {
        rows.clear()
        rows.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = GroupHolder(
        ItemOwnerTableGroupBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: GroupHolder, position: Int) = holder.bind(rows[position])
    override fun getItemCount() = rows.size

    inner class GroupHolder(private val binding: ItemOwnerTableGroupBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(row: OwnerTableGroupRow) {
            binding.tvGroupTable.text = row.title
            binding.tvGroupMeta.text = row.subtitle
            binding.tvGroupMeta.visibility = if (row.subtitle.isBlank()) android.view.View.GONE else android.view.View.VISIBLE
            binding.tvGroupSummary.text = row.summary
            binding.tvGroupWait.text = row.waitText
            binding.tvGroupWait.visibility = if (row.waitText.isBlank()) android.view.View.GONE else android.view.View.VISIBLE
            binding.tvGroupCount.text = row.count.toString()
            binding.root.setOnClickListener { onClick(row) }
        }
    }
}
