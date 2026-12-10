package com.ute.quanlydatban.util

import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.snackbar.Snackbar
import com.ute.quanlydatban.R

object SnackbarHelper {

    private const val DURATION_DEFAULT_MS = 2500
    private const val MAX_LINES = 2

    fun show(view: View, message: String, action: (() -> Unit)? = null) {
        showStyled(
            view = view,
            message = message,
            iconRes = R.drawable.ic_dialog_info,
            iconTintRes = R.color.booktable_orange,
            action = action
        )
    }

    fun showSuccess(view: View, message: String, action: (() -> Unit)? = null) {
        showStyled(
            view = view,
            message = message,
            iconRes = R.drawable.ic_confirm_check,
            iconTintRes = R.color.order_status_served_text,
            action = action
        )
    }

    fun showError(view: View, message: String, action: (() -> Unit)? = null) {
        showStyled(
            view = view,
            message = message,
            iconRes = R.drawable.ic_dialog_close,
            iconTintRes = R.color.app_dialog_destructive,
            action = action
        )
    }

    private fun showStyled(
        view: View,
        message: String,
        @DrawableRes iconRes: Int,
        @ColorRes iconTintRes: Int,
        action: (() -> Unit)?
    ) {
        val context = view.context
        val duration = if (action != null) Snackbar.LENGTH_LONG else DURATION_DEFAULT_MS
        val snackbar = Snackbar.make(view, message, duration)

        findBottomNav(view.rootView)?.takeIf { it.isShown }?.let { bottomNav ->
            snackbar.anchorView = bottomNav
        }

        val snackbarView = snackbar.view
        snackbarView.background = ContextCompat.getDrawable(context, R.drawable.bg_snackbar_rounded)
        snackbarView.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.app_snackbar_bg))

        val margin = context.resources.getDimensionPixelSize(R.dimen.app_snackbar_margin)
        val params = snackbarView.layoutParams
        if (params is ViewGroup.MarginLayoutParams) {
            params.setMargins(margin, params.topMargin, margin, margin)
            snackbarView.layoutParams = params
        }

        val textView = snackbarView.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
        textView?.apply {
            setTextColor(ContextCompat.getColor(context, R.color.white))
            maxLines = MAX_LINES
            val iconSize = context.resources.getDimensionPixelSize(R.dimen.app_snackbar_icon_size)
            val icon = ContextCompat.getDrawable(context, iconRes)?.mutate()?.apply {
                setBounds(0, 0, iconSize, iconSize)
                DrawableCompat.setTint(this, ContextCompat.getColor(context, iconTintRes))
            }
            compoundDrawablePadding = context.resources.getDimensionPixelSize(R.dimen.booking_time_chip_icon_padding)
            setCompoundDrawables(icon, null, null, null)
        }

        if (action != null) {
            snackbar.setActionTextColor(ContextCompat.getColor(context, R.color.booktable_orange))
            snackbar.setAction(context.getString(R.string.snackbar_action_close)) { action() }
        }

        snackbar.show()
    }

    private fun findBottomNav(root: View?): BottomNavigationView? {
        if (root is BottomNavigationView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findBottomNav(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }
}
