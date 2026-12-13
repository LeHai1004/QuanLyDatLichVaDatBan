package com.ute.quanlydatban.util

data class OrderPriceBreakdown(
    val subtotal: Long,
    val voucherDiscount: Long,
    val total: Long,
    val deposit: Long,
    val depositApplied: Long,
    val depositExcess: Long,
    val remaining: Long
)

fun calculateOrderPriceBreakdown(
    subtotal: Long,
    voucherDiscount: Long,
    deposit: Long
): OrderPriceBreakdown {
    val safeSubtotal = subtotal.coerceAtLeast(0L)
    val safeDiscount = voucherDiscount.coerceAtLeast(0L).coerceAtMost(safeSubtotal)
    val safeDeposit = deposit.coerceAtLeast(0L)
    val total = maxOf(0L, safeSubtotal - safeDiscount)
    val depositApplied = minOf(safeDeposit, total)
    return OrderPriceBreakdown(
        subtotal = safeSubtotal,
        voucherDiscount = safeDiscount,
        total = total,
        deposit = safeDeposit,
        depositApplied = depositApplied,
        depositExcess = safeDeposit - depositApplied,
        remaining = total - depositApplied
    )
}
