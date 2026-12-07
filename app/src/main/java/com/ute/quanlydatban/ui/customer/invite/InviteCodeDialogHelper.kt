package com.ute.quanlydatban.ui.customer.invite

import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.databinding.DialogInviteCodeBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.InviteFriendsViewModel

object InviteCodeDialogHelper {
    fun show(activity: AppCompatActivity, root: View, viewModel: InviteFriendsViewModel) {
        val dialogBinding = DialogInviteCodeBinding.inflate(activity.layoutInflater)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.invite_join_dialog_title)
            .setView(dialogBinding.root)
            .create()

        dialogBinding.etCode.setSingleLine()
        dialogBinding.etCode.hint = activity.getString(R.string.invite_join_dialog_hint)
        dialogBinding.btnCancel.setText(R.string.split_bill_dialog_btn_cancel)
        dialogBinding.btnSearch.setText(R.string.invite_join_dialog_btn_join)
        dialogBinding.btnCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.btnSearch.setOnClickListener {
            val code = dialogBinding.etCode.text?.toString().orEmpty().trim().uppercase(java.util.Locale.ROOT)
            if (code.isBlank()) {
                SnackbarHelper.show(root, activity.getString(R.string.invite_join_error_empty_code))
                return@setOnClickListener
            }
            setLoading(activity, dialogBinding, true)
            viewModel.findAndValidateInviteCode(code) { booking, restaurant, error ->
                if (activity.isFinishing || activity.isDestroyed) return@findAndValidateInviteCode
                if (booking != null && (error == "ALREADY_ACCEPTED" || error == "SELF_INVITE")) {
                    dialog.dismiss()
                    openBooking(activity, booking)
                    return@findAndValidateInviteCode
                }
                if (error != null || booking == null) {
                    setLoading(activity, dialogBinding, false)
                    SnackbarHelper.show(root, error ?: activity.getString(R.string.invite_join_error_invalid_code))
                    return@findAndValidateInviteCode
                }
                viewModel.getInviteConfirmationDetails(booking) { hostName, emptySeats ->
                    if (activity.isFinishing || activity.isDestroyed) return@getInviteConfirmationDetails
                    dialog.dismiss()
                    showConfirmation(activity, root, viewModel, booking, restaurant, hostName, emptySeats)
                }
            }
        }
        dialog.show()
    }

    private fun setLoading(
        activity: AppCompatActivity,
        binding: DialogInviteCodeBinding,
        loading: Boolean
    ) {
        binding.btnSearch.isEnabled = !loading
        binding.btnCancel.isEnabled = !loading
        binding.etCode.isEnabled = !loading
        binding.btnSearch.text = activity.getString(
            if (loading) R.string.invite_join_loading else R.string.invite_join_dialog_btn_join
        )
        binding.progressSearch.visibility = if (loading) View.VISIBLE else View.GONE
    }

    private fun showConfirmation(
        activity: AppCompatActivity,
        root: View,
        viewModel: InviteFriendsViewModel,
        booking: Booking,
        restaurant: Restaurant?,
        hostName: String,
        emptySeats: Long
    ) {
        val maxGuests = booking.guests.takeIf { it > 0L } ?: 2L
        val hostLine = if (hostName.isBlank()) activity.getString(R.string.invite_host_label)
        else activity.getString(R.string.invite_join_host_name_format, hostName)
        val info = activity.getString(
            R.string.invite_join_confirm_info_format,
            restaurant?.name ?: activity.getString(R.string.invite_restaurant_fallback),
            booking.time,
            booking.date,
            hostLine,
            emptySeats,
            maxGuests
        )
        AlertDialog.Builder(activity)
            .setTitle(R.string.invite_join_confirm_title)
            .setMessage(info)
            .setPositiveButton(R.string.invite_join_btn_accept) { _, _ ->
                viewModel.acceptInvite(booking) { success, error ->
                    if (activity.isFinishing || activity.isDestroyed) return@acceptInvite
                    if (success) openBooking(activity, booking)
                    else SnackbarHelper.show(root, error ?: activity.getString(R.string.invite_join_error_invalid_code))
                }
            }
            .setNegativeButton(R.string.invite_join_btn_decline, null)
            .show()
    }

    private fun openBooking(activity: AppCompatActivity, booking: Booking) {
        activity.startActivity(InviteFriendsActivity.newIntent(activity, booking.id, booking.restaurantId))
    }
}
