package com.ute.quanlydatban.ui.customer.booking

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.Booking
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.databinding.ActivityTableQrScanBinding
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.CheckInViewModel
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class TableQRScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTableQrScanBinding

    private var bookingId: String = ""
    private var restaurantId: String = ""
    private var activeBooking: Booking? = null
    private var quickActionsOnly: Boolean = false

    private val checkInViewModel by lazy {
        androidx.lifecycle.ViewModelProvider(this, CheckInViewModel.Factory())[CheckInViewModel::class.java]
    }

    private var cameraExecutor: ExecutorService? = null
    private var isScanningActive: Boolean = true
    private val barcodeScanner by lazy { BarcodeScanning.getClient() }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startCamera()
        } else {
            SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_invalid))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityTableQrScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        cameraExecutor = Executors.newSingleThreadExecutor()

        initIntentData()
        setupListeners()
        quickActionsOnly = intent.getBooleanExtra(EXTRA_QUICK_ACTIONS_ONLY, false)
        binding.cardTableInfo.visibility = if (quickActionsOnly) View.VISIBLE else View.GONE
        if (quickActionsOnly) {
            binding.cvCameraContainer.visibility = View.GONE
            binding.llInfoCard.visibility = View.GONE
            binding.llBottomAction.visibility = View.GONE
            binding.llQuickActions.visibility = View.GONE
            binding.llQuickActions.layoutParams = binding.llQuickActions.layoutParams.apply {
                (this as android.widget.LinearLayout.LayoutParams).height = 0
                (this as android.widget.LinearLayout.LayoutParams).weight = 1f
            }
            binding.btnManualInput.visibility = View.GONE
            binding.tvTitle.setText(R.string.table_quick_actions_title)
            binding.tvSubtitle.setText(R.string.table_quick_actions_subtitle)
        } else {
            checkCameraPermissionAndStart()
        }
        loadBookingForQuickActions()
    }

    private fun initIntentData() {
        bookingId = intent.getStringExtra(EXTRA_BOOKING_ID).orEmpty()
        restaurantId = intent.getStringExtra(EXTRA_RESTAURANT_ID).orEmpty()

        if (bookingId.isEmpty() || restaurantId.isEmpty()) {
            SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_invalid))
        }
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnManualInput.setOnClickListener {
            showManualInputDialog()
        }

        binding.btnOrderForMyTable.setOnClickListener {
            activeBooking?.let(::openTableOrder)
        }

        binding.btnCallStaff.setOnClickListener {
            val booking = activeBooking ?: return@setOnClickListener
            CustomerServiceRequestBottomSheet.newInstance(booking.id, booking.restaurantId)
                .show(supportFragmentManager, SERVICE_REQUEST_SHEET_TAG)
        }
    }

    private fun loadBookingForQuickActions() {
        if (bookingId.isBlank() || restaurantId.isBlank()) return
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        checkInViewModel.booking.observe(this) { booking ->
            val status = booking?.let { BookingStatus.from(it.status) }
            if (booking != null && booking.userId == userId &&
                booking.restaurantId == restaurantId && booking.tableId.isNotBlank() &&
                (status == BookingStatus.CHECKED_IN || status == BookingStatus.SERVING)
            ) {
                activeBooking = booking
                binding.tvServingBadge.visibility = if (status == BookingStatus.SERVING && quickActionsOnly) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
                binding.llQuickActions.visibility = View.VISIBLE
            }
        }
        checkInViewModel.restaurant.observe(this) { restaurant ->
            val name = restaurant?.name?.trim().orEmpty()
            if (quickActionsOnly && name.isNotBlank()) {
                binding.tvRestaurantName.text = name
                binding.tvRestaurantName.visibility = View.VISIBLE
            } else {
                binding.tvRestaurantName.visibility = View.GONE
            }
        }
        checkInViewModel.table.observe(this) { table ->
            val currentTable = table?.takeIf { it.id == activeBooking?.tableId }
            if (quickActionsOnly && currentTable != null && currentTable.name.isNotBlank() && currentTable.floor > 0) {
                binding.tvActiveTableLabel.text = getString(
                    R.string.active_bookings_table_format,
                    currentTable.name,
                    currentTable.floor
                )
                binding.tvActiveTableLabel.visibility = View.VISIBLE
            } else {
                binding.tvActiveTableLabel.visibility = View.GONE
            }
        }
        checkInViewModel.loadDetails(bookingId, restaurantId)
    }

    private fun openTableOrder(booking: Booking) {
        startActivity(Intent(this, TableOrderActivity::class.java).apply {
            putExtra(TableOrderActivity.EXTRA_BOOKING_ID, booking.id)
            putExtra(TableOrderActivity.EXTRA_RESTAURANT_ID, booking.restaurantId)
            putExtra(TableOrderActivity.EXTRA_TABLE_ID, booking.tableId)
        })
    }

    private fun checkCameraPermissionAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.previewView.surfaceProvider)
                }
                val imageAnalysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                imageAnalysis.setAnalyzer(cameraExecutor ?: Executors.newSingleThreadExecutor()) { imageProxy ->
                    processImageProxy(imageProxy)
                }

                val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageAnalysis)
            } catch (e: Exception) {
                Log.e("TableQRScan", "Lỗi khởi động camera: ${e.message}", e)
                SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_invalid))
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @OptIn(ExperimentalGetImage::class)
    private fun processImageProxy(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage != null && isScanningActive) {
            val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
            barcodeScanner.process(image)
                .addOnSuccessListener { barcodes ->
                    for (barcode in barcodes) {
                        val rawValue = barcode.rawValue
                        if (!rawValue.isNullOrBlank() && isScanningActive) {
                            isScanningActive = false
                            runOnUiThread {
                                verifyAndOpenTableOrder(rawValue)
                            }
                            break
                        }
                    }
                }
                .addOnFailureListener { e ->
                    Log.e("TableQRScan", "Lỗi quét barcode: ${e.message}", e)
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        } else {
            imageProxy.close()
        }
    }

    private fun showManualInputDialog() {
        val container = FrameLayout(this)
        val padding = (20 * resources.displayMetrics.density).toInt()
        val editText = EditText(this).apply {
            hint = getString(R.string.table_qr_dialog_manual_hint)
            setSingleLine(true)
        }
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(padding, padding / 2, padding, padding / 2)
        }
        container.addView(editText, params)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.table_qr_dialog_manual_title)
            .setMessage(R.string.table_qr_dialog_manual_message)
            .setView(container)
            .setPositiveButton(R.string.table_qr_dialog_manual_confirm) { dialog, _ ->
                val code = editText.text.toString().trim()
                if (code.isNotEmpty()) {
                    isScanningActive = false
                    verifyAndOpenTableOrder(code)
                } else {
                    SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_empty))
                }
                dialog.dismiss()
            }
            .setNegativeButton(R.string.table_qr_dialog_manual_cancel) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    private fun verifyAndOpenTableOrder(scannedCode: String) {
        binding.pbScanning.visibility = View.VISIBLE
        val cleanCode = scannedCode.trim().lowercase()

        val firestore = FirebaseFirestore.getInstance()
        val userId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()

        firestore.collection("restaurants").document(restaurantId)
            .collection("tables").get()
            .addOnSuccessListener { tableSnap ->
                var matchedTableId = ""
                for (doc in tableSnap.documents) {
                    val id = doc.id.lowercase()
                    val qrCode = doc.getString("qrCode").orEmpty().lowercase()
                    val name = doc.getString("name").orEmpty().lowercase()
                    if (id == cleanCode || qrCode == cleanCode || name == cleanCode) {
                        matchedTableId = doc.id
                        break
                    }
                }

                if (matchedTableId.isEmpty()) {
                    binding.pbScanning.visibility = View.GONE
                    SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_invalid))
                    resumeScanningDelay()
                    return@addOnSuccessListener
                }

                firestore.collection("bookings").document(bookingId).get()
                    .addOnSuccessListener { bSnap ->
                        binding.pbScanning.visibility = View.GONE
                        val b = bSnap.toObject(Booking::class.java)?.copy(id = bSnap.id)
                        if (b == null || b.userId != userId || b.restaurantId != restaurantId) {
                            SnackbarHelper.show(binding.root, getString(R.string.table_qr_scan_no_active_booking))
                            resumeScanningDelay()
                            return@addOnSuccessListener
                        }

                        val st = BookingStatus.from(b.status)
                        if (st != BookingStatus.CHECKED_IN && st != BookingStatus.SERVING) {
                            SnackbarHelper.show(binding.root, getString(R.string.table_qr_scan_no_active_booking))
                            resumeScanningDelay()
                            return@addOnSuccessListener
                        }

                        if (matchedTableId != b.tableId) {
                            SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_wrong_table))
                            resumeScanningDelay()
                            return@addOnSuccessListener
                        }

                        openTableOrder(b)
                        finish()
                    }
                    .addOnFailureListener {
                        binding.pbScanning.visibility = View.GONE
                        SnackbarHelper.show(binding.root, getString(R.string.table_qr_scan_no_active_booking))
                        resumeScanningDelay()
                    }
            }
            .addOnFailureListener {
                binding.pbScanning.visibility = View.GONE
                SnackbarHelper.show(binding.root, getString(R.string.table_qr_error_invalid))
                resumeScanningDelay()
            }
    }

    private fun resumeScanningDelay() {
        Handler(Looper.getMainLooper()).postDelayed({
            isScanningActive = true
        }, 2000)
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor?.shutdown()
        barcodeScanner.close()
    }

    companion object {
        private const val SERVICE_REQUEST_SHEET_TAG = "table_service_request"
        const val EXTRA_BOOKING_ID = "extra_booking_id"
        const val EXTRA_RESTAURANT_ID = "extra_restaurant_id"
        const val EXTRA_QUICK_ACTIONS_ONLY = "extra_quick_actions_only"
    }
}
