package com.ute.quanlydatban.ui.customer.invite

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.Restaurant
import com.ute.quanlydatban.util.AppDialog
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.InviteFriendsViewModel

object InviteCodeDialogHelper {
    fun show(activity: AppCompatActivity, root: View, viewModel: InviteFriendsViewModel) {
        AppDialog.input(
            context = activity,
            title = activity.getString(R.string.invite_join_dialog_title),
            hint = activity.getString(R.string.invite_join_dialog_hint),
            positiveText = activity.getString(R.string.invite_join_dialog_btn_join),
            negativeText = activity.getString(R.string.split_bill_dialog_btn_cancel),
            onSubmit = { rawCode ->
                val code = rawCode.trim().uppercase(java.util.Locale.ROOT)
                viewModel.findAndValidateInviteCode(code) { booking, restaurant, error ->
                    if (activity.isFinishing || activity.isDestroyed) return@findAndValidateInviteCode
                    if (booking != null && (error == "ALREADY_ACCEPTED" || error == "SELF_INVITE")) {
                        openBooking(activity, booking)
                        return@findAndValidateInviteCode
                    }
                    if (error != null || booking == null) {
                        SnackbarHelper.show(root, error ?: activity.getString(R.string.invite_join_error_invalid_code))
                        return@findAndValidateInviteCode
                    }
                    viewModel.getInviteConfirmationDetails(booking) { hostName, emptySeats ->
                        if (activity.isFinishing || activity.isDestroyed) return@getInviteConfirmationDetails
                        showConfirmation(activity, root, viewModel, booking, restaurant, hostName, emptySeats)
                    }
                }
            }
        )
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
        AppDialog.confirm(
            context = activity,
            title = activity.getString(R.string.invite_join_confirm_title),
            message = info,
            positiveText = activity.getString(R.string.invite_join_btn_accept),
            negativeText = activity.getString(R.string.invite_join_btn_decline),
            destructive = false,
            onPositive = {
                viewModel.acceptInvite(booking) { success, error ->
                    if (activity.isFinishing || activity.isDestroyed) return@acceptInvite
                    if (success) openBooking(activity, booking)
                    else SnackbarHelper.show(root, error ?: activity.getString(R.string.invite_join_error_invalid_code))
                }
            }
        )
    }

    private fun openBooking(activity: AppCompatActivity, booking: Booking) {
        activity.startActivity(InviteFriendsActivity.newIntent(activity, booking.id, booking.restaurantId))
    }
}
