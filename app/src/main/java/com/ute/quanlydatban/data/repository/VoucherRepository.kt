package com.ute.quanlydatban.data.repository

import android.util.Log
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.ute.quanlydatban.data.model.UserVoucher
import com.ute.quanlydatban.data.model.Voucher
import com.ute.quanlydatban.data.model.VoucherType
import com.ute.quanlydatban.util.formatMoney

class VoucherRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) : BaseRepository<Voucher>(firestore.collection("vouchers"), Voucher::class.java) {

    companion object {
        const val ERROR_VOUCHER_NOT_AVAILABLE = "VOUCHER_NOT_AVAILABLE"
        const val ERROR_VOUCHER_USE_FAILED = "VOUCHER_USE_FAILED"
        const val ERROR_VOUCHER_RELEASE_FAILED = "VOUCHER_RELEASE_FAILED"
        const val ERROR_BOOKING_NOT_FOUND = "BOOKING_NOT_FOUND"
        private const val TAG = "VoucherRepository"
    }

    private fun parseVoucher(doc: DocumentSnapshot): Voucher {
        val raw = doc.toObject(Voucher::class.java) ?: Voucher()
        val activeVal = doc.getBoolean("active") ?: true
        val resIdVal = doc.getString("restaurantId").orEmpty()
        val maxDiscountVal = doc.getLong("maxDiscount") ?: 0L
        val valueVal = doc.getLong("value") ?: raw.value
        val minOrderVal = doc.getLong("minOrder") ?: raw.minOrder
        val expiryVal = doc.getLong("expiry") ?: raw.expiry
        val codeVal = doc.getString("code").orEmpty().ifEmpty { raw.code }
        val typeVal = doc.getString("type").orEmpty().ifEmpty { raw.type }
        return Voucher(
            id = if (raw.id.isNotBlank()) raw.id else doc.id,
            restaurantId = resIdVal,
            code = codeVal,
            type = typeVal,
            value = valueVal,
            minOrder = minOrderVal,
            maxDiscount = maxDiscountVal,
            expiry = expiryVal,
            active = activeVal,
            pointsCost = doc.getLong("pointsCost") ?: raw.pointsCost
        )
    }

    /**
     * Tính giảm viết thành 1 hàm duy nhất calculateDiscount() trong VoucherRepository:
     * amount trừ thẳng; percent = tổng * value / 100 làm tròn xuống đồng,
     * không vượt maxDiscount (nếu > 0), không vượt tổng hóa đơn.
     */
    fun calculateDiscount(voucher: Voucher, totalBill: Long): Long {
        if (totalBill <= 0L || !voucher.active) return 0L
        val rawDiscount = when (voucher.type) {
            VoucherType.AMOUNT -> voucher.value
            VoucherType.PERCENT -> (totalBill * voucher.value) / 100L
            else -> 0L
        }
        val cappedDiscount = if (voucher.type == VoucherType.PERCENT && voucher.maxDiscount > 0L) {
            rawDiscount.coerceAtMost(voucher.maxDiscount)
        } else {
            rawDiscount
        }
        return cappedDiscount.coerceAtLeast(0L).coerceAtMost(totalBill)
    }

    /**
     * Tải danh sách voucher khả dụng cho khách hàng + trạng thái userVoucher
     */
    fun getVouchersForCustomer(
        userId: String,
        restaurantId: String,
        onResult: (Result<List<Pair<Voucher, UserVoucher?>>>) -> Unit
    ) {
        collection.get()
            .addOnSuccessListener { vSnap ->
                Log.e("VoucherDebug", "Customer getVouchers total docs: ${vSnap.size()}")
                val allVouchers = vSnap.documents.mapNotNull { doc ->
                    try {
                        parseVoucher(doc)
                    } catch (e: Exception) {
                        Log.e("VoucherDebug", "Customer parse error: ${e.message}", e)
                        null
                    }
                }
                Log.e("VoucherDebug", "Customer valid active vouchers count: ${allVouchers.size}")

                if (userId.isBlank()) {
                    onResult(Result.success(allVouchers.map { Pair(it, null) }))
                    return@addOnSuccessListener
                }

                firestore.collection("userVouchers")
                    .whereEqualTo("userId", userId)
                    .get()
                    .addOnSuccessListener { uvSnap ->
                        val userVouchersMap = uvSnap.toObjects(UserVoucher::class.java)
                            .groupBy { it.voucherId }
                            .mapValues { (_, records) ->
                                records.firstOrNull { it.used }
                                    ?: records.maxByOrNull { it.usedAt }
                            }

                        val resultList = allVouchers.map { voucher ->
                            Pair(voucher, userVouchersMap[voucher.id])
                        }
                        onResult(Result.success(resultList))
                    }
                    .addOnFailureListener { err ->
                        Log.e("VoucherDebug", "Customer load userVouchers error: ${err.message}", err)
                        onResult(Result.success(allVouchers.map { Pair(it, null) }))
                    }
            }
            .addOnFailureListener { err ->
                Log.e("VoucherDebug", "Lỗi getVouchersForCustomer: ${err.message}", err)
                onResult(Result.failure(err))
            }
    }

    /**
     * Nhập mã voucher: kiểm tra tính hợp lệ
     */
    fun applyVoucherCode(
        userId: String,
        code: String,
        totalBill: Long,
        restaurantId: String,
        onResult: (Result<Voucher>) -> Unit
    ) {
        val cleanCode = code.trim().uppercase()
        if (cleanCode.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("Vui lòng nhập mã ưu đãi.")))
            return
        }

        collection.whereEqualTo("code", cleanCode).get()
            .addOnSuccessListener { snap ->
                val doc = snap.documents.firstOrNull()
                val voucher = if (doc != null) parseVoucher(doc) else null
                if (voucher == null) {
                    onResult(Result.failure(IllegalArgumentException("Mã voucher không hợp lệ hoặc không tồn tại.")))
                    return@addOnSuccessListener
                }

                if (!voucher.active) {
                    onResult(Result.failure(IllegalArgumentException("Voucher tạm thời ngưng áp dụng.")))
                    return@addOnSuccessListener
                }

                if (voucher.restaurantId.isNotBlank() && restaurantId.isNotBlank() && voucher.restaurantId != restaurantId) {
                    onResult(Result.failure(IllegalArgumentException("Mã voucher này không áp dụng cho nhà hàng này.")))
                    return@addOnSuccessListener
                }

                val now = System.currentTimeMillis()
                if (voucher.expiry in 1..<now) {
                    onResult(Result.failure(IllegalArgumentException("Mã voucher này đã hết hạn sử dụng.")))
                    return@addOnSuccessListener
                }

                if (totalBill == 0L) {
                    onResult(Result.failure(IllegalArgumentException("Giỏ hàng trống. Vui lòng chọn món trước khi áp dụng mã.")))
                    return@addOnSuccessListener
                }

                if (totalBill < voucher.minOrder) {
                    onResult(Result.failure(IllegalArgumentException("Đơn hàng chưa đạt giá trị tối thiểu ${formatMoney(voucher.minOrder)}.")))
                    return@addOnSuccessListener
                }

                if (userId.isNotBlank()) {
                    firestore.collection("userVouchers")
                        .whereEqualTo("userId", userId)
                        .whereEqualTo("voucherId", voucher.id)
                        .get()
                        .addOnSuccessListener { uvSnap ->
                            val uv = uvSnap.toObjects(UserVoucher::class.java).firstOrNull()
                            if (uv?.used == true) {
                                onResult(Result.failure(IllegalArgumentException("Mã voucher này đã được sử dụng.")))
                            } else {
                                onResult(Result.success(voucher))
                            }
                        }
                        .addOnFailureListener {
                            onResult(Result.success(voucher))
                        }
                } else {
                    onResult(Result.success(voucher))
                }
            }
            .addOnFailureListener { err ->
                Log.e(TAG, "Lỗi applyVoucherCode: ${err.message}", err)
                onResult(Result.failure(err))
            }
    }

    /**
     * Dùng voucher với Transaction để chặn dùng 2 lần
     */
    fun useVoucherTransaction(
        userId: String,
        voucherId: String,
        bookingId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        if (userId.isBlank() || voucherId.isBlank() || bookingId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_VOUCHER_NOT_AVAILABLE)))
            return
        }

        val voucherRef = firestore.collection("vouchers").document(voucherId)
        val userVouchers = firestore.collection("userVouchers")
            .whereEqualTo("userId", userId)
            .whereEqualTo("voucherId", voucherId)
            .whereEqualTo("used", false)
            .limit(1)
        val bookingRef = firestore.collection("bookings").document(bookingId)

        voucherRef.get()
            .addOnSuccessListener { voucherSnapshot ->
                if (!voucherSnapshot.exists()) {
                    onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_NOT_AVAILABLE)))
                    return@addOnSuccessListener
                }

                if ((voucherSnapshot.getLong("pointsCost") ?: 0L) <= 0L) {
                    firestore.runTransaction { transaction ->
                        if (!transaction.get(bookingRef).exists()) {
                            throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
                        }
                        Unit
                    }.addOnSuccessListener {
                        onResult(Result.success(Unit))
                    }.addOnFailureListener { error ->
                        Log.e(TAG, "useVoucherTransaction booking validation failed: ${error.message}", error)
                        onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_USE_FAILED, error)))
                    }
                    return@addOnSuccessListener
                }

                userVouchers.get()
                    .addOnSuccessListener { querySnapshot ->
                        val userVoucherRef = querySnapshot.documents.firstOrNull()?.reference
                        if (userVoucherRef == null) {
                            onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_NOT_AVAILABLE)))
                            return@addOnSuccessListener
                        }

                        firestore.runTransaction { transaction ->
                            val userVoucherSnapshot = transaction.get(userVoucherRef)
                            val bookingSnapshot = transaction.get(bookingRef)
                            if (!bookingSnapshot.exists()) {
                                throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
                            }
                            if (!userVoucherSnapshot.exists() ||
                                userVoucherSnapshot.getString("userId") != userId ||
                                userVoucherSnapshot.getString("voucherId") != voucherId ||
                                userVoucherSnapshot.getBoolean("used") != false
                            ) {
                                throw IllegalStateException(ERROR_VOUCHER_NOT_AVAILABLE)
                            }

                            transaction.update(
                                userVoucherRef,
                                mapOf("used" to true, "usedAt" to System.currentTimeMillis())
                            )
                            transaction.update(bookingRef, "voucherId", voucherId)
                            Unit
                        }.addOnSuccessListener {
                            onResult(Result.success(Unit))
                        }.addOnFailureListener { error ->
                            Log.e(TAG, "useVoucherTransaction failed: ${error.message}", error)
                            val resultError = if (
                                error.message == ERROR_VOUCHER_NOT_AVAILABLE ||
                                error.message == ERROR_BOOKING_NOT_FOUND
                            ) {
                                error
                            } else {
                                IllegalStateException(ERROR_VOUCHER_USE_FAILED, error)
                            }
                            onResult(Result.failure(resultError))
                        }
                    }
                    .addOnFailureListener { error ->
                        Log.e(TAG, "useVoucherTransaction query failed: ${error.message}", error)
                        onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_USE_FAILED, error)))
                    }
            }
            .addOnFailureListener { error ->
                Log.e(TAG, "useVoucherTransaction voucher read failed: ${error.message}", error)
                onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_USE_FAILED, error)))
            }
    }

    /**
     * Hủy hoặc hết hạn đơn: trả voucher (used = false)
     */
    fun releaseVoucher(bookingId: String, onResult: (Result<Unit>) -> Unit) {
        if (bookingId.isBlank()) {
            onResult(Result.failure(IllegalArgumentException(ERROR_BOOKING_NOT_FOUND)))
            return
        }

        val bookingRef = firestore.collection("bookings").document(bookingId)
        bookingRef.get().addOnSuccessListener { bSnap ->
            if (!bSnap.exists()) {
                onResult(Result.failure(IllegalStateException(ERROR_BOOKING_NOT_FOUND)))
                return@addOnSuccessListener
            }

            val voucherId = bSnap.getString("voucherId").orEmpty()
            val userId = bSnap.getString("userId").orEmpty()

            if (voucherId.isBlank()) {
                onResult(Result.success(Unit))
                return@addOnSuccessListener
            }

            val usedVoucherQuery = firestore.collection("userVouchers")
                .whereEqualTo("userId", userId)
                .whereEqualTo("voucherId", voucherId)
                .whereEqualTo("used", true)
                .limit(1)
            usedVoucherQuery.get()
                .addOnSuccessListener { querySnapshot ->
                    val userVoucherRef = querySnapshot.documents.firstOrNull()?.reference
                    if (userVoucherRef == null) {
                        voucherRefFor(voucherId).get()
                            .addOnSuccessListener { voucherSnapshot ->
                                val pointsCost = voucherSnapshot.getLong("pointsCost") ?: 0L
                                if (pointsCost > 0L) {
                                    onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_NOT_AVAILABLE)))
                                } else {
                                    clearBookingVoucher(bookingRef, voucherId, onResult)
                                }
                            }
                            .addOnFailureListener { error ->
                                Log.e(TAG, "releaseVoucher voucher read failed: ${error.message}", error)
                                onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, error)))
                            }
                        return@addOnSuccessListener
                    }

                    firestore.runTransaction { transaction ->
                        val bookingSnapshot = transaction.get(bookingRef)
                        val userVoucherSnapshot = transaction.get(userVoucherRef)
                        if (!bookingSnapshot.exists()) {
                            throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
                        }
                        val currentVoucherId = bookingSnapshot.getString("voucherId").orEmpty()
                        if (currentVoucherId.isBlank()) {
                            return@runTransaction Unit
                        }
                        if (currentVoucherId != voucherId ||
                            !userVoucherSnapshot.exists() ||
                            userVoucherSnapshot.getString("userId") != userId ||
                            userVoucherSnapshot.getString("voucherId") != voucherId ||
                            userVoucherSnapshot.getBoolean("used") != true
                        ) {
                            throw IllegalStateException(ERROR_VOUCHER_NOT_AVAILABLE)
                        }

                        transaction.update(
                            userVoucherRef,
                            mapOf("used" to false, "usedAt" to 0L)
                        )
                        transaction.update(
                            bookingRef,
                            mapOf("voucherId" to "", "voucherDiscountAmount" to 0L)
                        )
                        Unit
                    }.addOnSuccessListener {
                        onResult(Result.success(Unit))
                    }.addOnFailureListener { error ->
                        Log.e(TAG, "releaseVoucher transaction failed: ${error.message}", error)
                        val resultError = if (
                            error.message == ERROR_VOUCHER_NOT_AVAILABLE ||
                            error.message == ERROR_BOOKING_NOT_FOUND
                        ) {
                            error
                        } else {
                            IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, error)
                        }
                        onResult(Result.failure(resultError))
                    }
                }
                .addOnFailureListener { error ->
                    Log.e(TAG, "releaseVoucher query failed: ${error.message}", error)
                    onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, error)))
                }
        }.addOnFailureListener { err ->
            Log.e(TAG, "releaseVoucher booking read failed: ${err.message}", err)
            onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, err)))
        }
    }

    private fun voucherRefFor(voucherId: String) = firestore.collection("vouchers").document(voucherId)

    private fun clearBookingVoucher(
        bookingRef: com.google.firebase.firestore.DocumentReference,
        voucherId: String,
        onResult: (Result<Unit>) -> Unit
    ) {
        firestore.runTransaction { transaction ->
            val bookingSnapshot = transaction.get(bookingRef)
            if (!bookingSnapshot.exists()) {
                throw IllegalStateException(ERROR_BOOKING_NOT_FOUND)
            }
            val currentVoucherId = bookingSnapshot.getString("voucherId").orEmpty()
            if (currentVoucherId.isNotBlank() && currentVoucherId != voucherId) {
                throw IllegalStateException(ERROR_VOUCHER_NOT_AVAILABLE)
            }
            if (currentVoucherId.isNotBlank()) {
                transaction.update(
                    bookingRef,
                    mapOf("voucherId" to "", "voucherDiscountAmount" to 0L)
                )
            }
            Unit
        }.addOnSuccessListener {
            onResult(Result.success(Unit))
        }.addOnFailureListener { error ->
            Log.e(TAG, "releaseVoucher booking update failed: ${error.message}", error)
            onResult(Result.failure(IllegalStateException(ERROR_VOUCHER_RELEASE_FAILED, error)))
        }
    }

    /**
     * Chủ quán: lấy danh sách voucher của nhà hàng
     */
    fun getOwnerVouchers(restaurantId: String, onResult: (Result<List<Voucher>>) -> Unit) {
        collection.get()
            .addOnSuccessListener { snap ->
                Log.e("VoucherDebug", "Firestore total vouchers docs: ${snap.size()}, restaurantId: $restaurantId")
                val vouchers = snap.documents.mapNotNull { doc ->
                    try {
                        parseVoucher(doc)
                    } catch (e: Exception) {
                        Log.e("VoucherDebug", "Parse voucher error: ${e.message}", e)
                        null
                    }
                }.filter { v ->
                    v.restaurantId == restaurantId || v.restaurantId.isBlank()
                }
                Log.e("VoucherDebug", "Filtered owner vouchers count: ${vouchers.size}")
                onResult(Result.success(vouchers))
            }
            .addOnFailureListener { err ->
                Log.e("VoucherDebug", "Lỗi getOwnerVouchers: ${err.message}", err)
                onResult(Result.failure(err))
            }
    }

    /**
     * Chủ quán: thêm hoặc sửa voucher
     */
    fun saveVoucher(voucher: Voucher, onResult: (Result<Unit>) -> Unit) {
        val targetId = if (voucher.id.isNotBlank()) voucher.id else "v_${voucher.code.uppercase().trim()}"
        val finalVoucher = voucher.copy(id = targetId, code = voucher.code.uppercase().trim())
        save(targetId, finalVoucher, onResult)
    }

    /**
     * Chủ quán: bật / tắt trạng thái active
     */
    fun toggleVoucherActive(voucherId: String, active: Boolean, onResult: (Result<Unit>) -> Unit) {
        update(voucherId, mapOf("active" to active), onResult)
    }
}
