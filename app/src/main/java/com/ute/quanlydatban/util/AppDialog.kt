package com.ute.quanlydatban.util

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ute.quanlydatban.R
import com.ute.quanlydatban.databinding.DialogAppBinding

object AppDialog {

    fun success(
        context: Context,
        title: String = context.getString(R.string.app_dialog_success_title),
        message: String,
        buttonText: String = context.getString(R.string.app_dialog_btn_ok),
        negativeText: String? = null,
        cancelable: Boolean = false,
        onClick: (() -> Unit)? = null,
        onNegative: (() -> Unit)? = null
    ) {
        showDialog(
            context = context,
            iconRes = R.drawable.ic_confirm_check,
            iconTintRes = R.color.order_status_served_text,
            iconBgRes = R.color.order_status_served_bg,
            title = title,
            message = message,
            positiveText = buttonText,
            positiveBgRes = R.color.booktable_orange,
            negativeText = negativeText,
            cancelable = cancelable,
            onPositive = onClick,
            onNegative = onNegative
        )
    }

    fun error(
        context: Context,
        title: String = context.getString(R.string.app_dialog_error_title),
        message: String,
        buttonText: String = context.getString(R.string.app_dialog_btn_ok),
        cancelable: Boolean = false,
        onClick: (() -> Unit)? = null
    ) {
        showDialog(
            context = context,
            iconRes = R.drawable.ic_dialog_close,
            iconTintRes = R.color.app_dialog_destructive,
            iconBgRes = R.color.app_dialog_destructive_bg,
            title = title,
            message = message,
            positiveText = buttonText,
            positiveBgRes = R.color.booktable_orange,
            negativeText = null,
            cancelable = cancelable,
            onPositive = onClick
        )
    }

    fun confirm(
        context: Context,
        title: String,
        message: String,
        positiveText: String,
        negativeText: String = context.getString(R.string.app_dialog_btn_cancel),
        destructive: Boolean = false,
        cancelable: Boolean = true,
        onPositive: () -> Unit,
        onNegative: (() -> Unit)? = null
    ) {
        showDialog(
            context = context,
            iconRes = R.drawable.ic_dialog_warning,
            iconTintRes = if (destructive) R.color.app_dialog_destructive else R.color.app_dialog_warning,
            iconBgRes = if (destructive) R.color.app_dialog_destructive_bg else R.color.app_dialog_warning_bg,
            title = title,
            message = message,
            positiveText = positiveText,
            positiveBgRes = if (destructive) R.color.app_dialog_destructive else R.color.booktable_orange,
            negativeText = negativeText,
            cancelable = cancelable,
            onPositive = onPositive,
            onNegative = onNegative
        )
    }

    fun warning(
        context: Context,
        title: String,
        message: String,
        positiveText: String,
        negativeText: String = context.getString(R.string.app_dialog_btn_cancel),
        destructive: Boolean = false,
        cancelable: Boolean = true,
        onPositive: () -> Unit,
        onNegative: (() -> Unit)? = null
    ) = confirm(context, title, message, positiveText, negativeText, destructive, cancelable, onPositive, onNegative)

    fun info(
        context: Context,
        title: String,
        message: String,
        positiveText: String = context.getString(R.string.app_dialog_btn_ok),
        negativeText: String? = null,
        cancelable: Boolean = true,
        onPositive: (() -> Unit)? = null,
        onNegative: (() -> Unit)? = null
    ) {
        showDialog(
            context = context,
            iconRes = R.drawable.ic_dialog_info,
            iconTintRes = R.color.booktable_orange,
            iconBgRes = R.color.order_status_cooking_bg,
            title = title,
            message = message,
            positiveText = positiveText,
            positiveBgRes = R.color.booktable_orange,
            negativeText = negativeText,
            cancelable = cancelable,
            onPositive = onPositive,
            onNegative = onNegative
        )
    }

    fun choice(
        context: Context,
        title: String,
        message: String,
        option1: String,
        option2: String,
        cancelText: String = context.getString(R.string.app_dialog_btn_cancel),
        cancelable: Boolean = true,
        onOption1: () -> Unit,
        onOption2: () -> Unit
    ) {
        if (!canShow(context)) return
        val binding = DialogAppBinding.inflate(LayoutInflater.from(context))
        val dialog = buildCardDialog(context, binding, cancelable)

        styleHeader(
            context = context,
            binding = binding,
            iconRes = R.drawable.ic_dialog_info,
            iconTintRes = R.color.booktable_orange,
            iconBgRes = R.color.order_status_cooking_bg,
            title = title,
            message = message
        )

        binding.llDialogButtons.visibility = View.GONE
        binding.llDialogChoices.visibility = View.VISIBLE
        binding.btnChoice1.text = option1
        binding.btnChoice2.text = option2
        binding.btnChoiceCancel.text = cancelText

        var handled = false
        binding.btnChoice1.setOnClickListener {
            if (handled) return@setOnClickListener
            handled = true
            dialog.dismiss()
            onOption1()
        }
        binding.btnChoice2.setOnClickListener {
            if (handled) return@setOnClickListener
            handled = true
            dialog.dismiss()
            onOption2()
        }
        binding.btnChoiceCancel.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    fun input(
        context: Context,
        title: String,
        message: String? = null,
        hint: String,
        positiveText: String,
        negativeText: String = context.getString(R.string.app_dialog_btn_cancel),
        cancelable: Boolean = true,
        onSubmit: (String) -> Unit
    ) {
        if (!canShow(context)) return
        val binding = DialogAppBinding.inflate(LayoutInflater.from(context))
        val dialog = buildCardDialog(context, binding, cancelable)

        styleHeader(
            context = context,
            binding = binding,
            iconRes = R.drawable.ic_dialog_info,
            iconTintRes = R.color.booktable_orange,
            iconBgRes = R.color.order_status_cooking_bg,
            title = title,
            message = message
        )

        binding.tilDialogInput.visibility = View.VISIBLE
        binding.tilDialogInput.hint = hint
        binding.btnDialogPositive.text = positiveText
        binding.btnDialogNegative.visibility = View.VISIBLE
        binding.btnDialogNegative.text = negativeText

        var submitted = false
        binding.btnDialogPositive.setOnClickListener {
            if (submitted) return@setOnClickListener
            val text = binding.etDialogInput.text?.toString()?.trim().orEmpty()
            if (text.isBlank()) {
                binding.tilDialogInput.error = context.getString(R.string.app_dialog_input_empty_error)
                return@setOnClickListener
            }
            binding.tilDialogInput.error = null
            submitted = true
            binding.btnDialogPositive.isEnabled = false
            dialog.dismiss()
            onSubmit(text)
        }
        binding.btnDialogNegative.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showDialog(
        context: Context,
        @DrawableRes iconRes: Int,
        @ColorRes iconTintRes: Int,
        @ColorRes iconBgRes: Int,
        title: String,
        message: String,
        positiveText: String,
        @ColorRes positiveBgRes: Int,
        negativeText: String?,
        cancelable: Boolean,
        onPositive: (() -> Unit)? = null,
        onNegative: (() -> Unit)? = null
    ) {
        if (!canShow(context)) return
        val binding = DialogAppBinding.inflate(LayoutInflater.from(context))
        val dialog = buildCardDialog(context, binding, cancelable)

        styleHeader(context, binding, iconRes, iconTintRes, iconBgRes, title, message)

        binding.btnDialogPositive.text = positiveText
        binding.btnDialogPositive.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, positiveBgRes))

        var handled = false
        binding.btnDialogPositive.setOnClickListener {
            if (handled) return@setOnClickListener
            handled = true
            binding.btnDialogPositive.isEnabled = false
            dialog.dismiss()
            onPositive?.invoke()
        }

        if (!negativeText.isNullOrBlank()) {
            binding.btnDialogNegative.visibility = View.VISIBLE
            binding.btnDialogNegative.text = negativeText
            binding.btnDialogNegative.setOnClickListener {
                if (handled) return@setOnClickListener
                handled = true
                binding.btnDialogNegative.isEnabled = false
                dialog.dismiss()
                onNegative?.invoke()
            }
        } else {
            binding.btnDialogNegative.visibility = View.GONE
        }

        dialog.show()
    }

    private fun styleHeader(
        context: Context,
        binding: DialogAppBinding,
        @DrawableRes iconRes: Int,
        @ColorRes iconTintRes: Int,
        @ColorRes iconBgRes: Int,
        title: String,
        message: String?
    ) {
        binding.ivDialogIcon.setImageResource(iconRes)
        ImageViewCompat.setImageTintList(
            binding.ivDialogIcon,
            ColorStateList.valueOf(ContextCompat.getColor(context, iconTintRes))
        )
        binding.flIconContainer.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, iconBgRes))
        binding.tvDialogTitle.text = title
        if (message.isNullOrBlank()) {
            binding.tvDialogMessage.visibility = View.GONE
        } else {
            binding.tvDialogMessage.visibility = View.VISIBLE
            binding.tvDialogMessage.text = message
        }
    }

    private fun buildCardDialog(
        context: Context,
        binding: DialogAppBinding,
        cancelable: Boolean
    ): AlertDialog {
        val dialog = MaterialAlertDialogBuilder(context)
            .setView(binding.root)
            .setCancelable(cancelable)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return dialog
    }

    private fun canShow(context: Context): Boolean {
        val activity = context as? Activity ?: return true
        return !activity.isFinishing && !activity.isDestroyed
    }
}
