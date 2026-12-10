package com.ute.quanlydatban.ui.owner.scan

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
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.appcompat.app.AlertDialog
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
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.ute.quanlydatban.R
import com.ute.quanlydatban.data.model.BookingStatus
import com.ute.quanlydatban.data.repository.BookingRepository
import com.ute.quanlydatban.databinding.ActivityOwnerQrScanBinding
import com.ute.quanlydatban.ui.owner.checkout.OwnerCheckoutActivity
import com.ute.quanlydatban.util.AppDialog
import com.ute.quanlydatban.util.SnackbarHelper
import com.ute.quanlydatban.viewmodel.OwnerCheckoutViewModel
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class OwnerQRScanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOwnerQrScanBinding
    private val viewModel: OwnerCheckoutViewModel by viewModels()

    private var cameraExecutor: ExecutorService? = null
    private var isScanningActive: Boolean = true
    private val barcodeScanner by lazy { BarcodeScanning.getClient() }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            startCamera()
        } else {
            SnackbarHelper.show(binding.root, getString(R.string.owner_scan_permission_denied))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityOwnerQrScanBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        cameraExecutor = Executors.newSingleThreadExecutor()

        setupListeners()
        observeViewModel()

        viewModel.initOwnerRestaurant()
        checkCameraPermissionAndStart()
    }

    private fun setupListeners() {
        binding.btnBack.setOnClickListener {
            finish()
        }

        binding.btnManualInput.setOnClickListener {
            showManualInputDialog()
        }
    }

    private fun observeViewModel() {
        viewModel.isScanProcessing.observe(this) { processing ->
            binding.flLoadingOverlay.visibility = if (processing) View.VISIBLE else View.GONE
        }

        viewModel.scanError.observe(this) { error ->
            if (!error.isNullOrBlank()) {
                SnackbarHelper.show(binding.root, scanErrorMessage(error))
                Handler(Looper.getMainLooper()).postDelayed({
                    isScanningActive = true
                }, 2000)
            }
        }

        viewModel.scanSuccessBooking.observe(this) { booking ->
            booking?.let(::showScanResult)
        }
    }

    private fun scanErrorMessage(error: String): String = when {
        error.contains(BookingRepository.ERROR_CHECKIN_WRONG_RESTAURANT) ->
            getString(R.string.owner_scan_error_wrong_restaurant)
        error.contains(BookingRepository.ERROR_CHECKIN_ALREADY_DONE) ->
            getString(R.string.owner_scan_error_already_serving)
        error.contains(BookingRepository.ERROR_CHECKIN_EXPIRED) ||
            error.contains(BookingRepository.ERROR_CHECKIN_NO_SHOW) ||
            error.contains(BookingRepository.ERROR_CHECKIN_CANCELLED) ->
            getString(R.string.owner_scan_error_cancelled)
        error.contains("BOOKING_ENDED") || error.contains("ALREADY_PAID") ->
            getString(R.string.owner_scan_error_booking_ended)
        error.contains(BookingRepository.ERROR_BOOKING_NOT_FOUND) ||
            error.contains(BookingRepository.ERROR_BOOKING_INVALID) ||
            error.contains(BookingRepository.ERROR_CHECKIN_WRONG_USER) ->
            getString(R.string.owner_scan_error_not_found)
        error.contains(BookingRepository.ERROR_BOOKING_STATUS_CONFLICT) ->
            getString(R.string.owner_scan_error_not_checked_in)
        else -> error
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
                Log.e("OwnerQRScanActivity", "Lỗi khởi động camera: ${e.message}", e)
                SnackbarHelper.show(binding.root, "Không thể mở camera. Vui lòng thử lại.")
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
                        if (barcode.valueType == Barcode.TYPE_TEXT || barcode.valueType == Barcode.TYPE_URL || barcode.rawValue != null) {
                            val rawValue = barcode.rawValue ?: barcode.displayValue.orEmpty()
                            if (rawValue.isNotBlank() && isScanningActive) {
                                isScanningActive = false
                                runOnUiThread {
                                    viewModel.processTicket(rawValue)
                                }
                                break
                            }
                        }
                    }
                }
                .addOnFailureListener {
                    // Tiếp tục phân tích frame tiếp theo
                }
                .addOnCompleteListener {
                    imageProxy.close()
                }
        } else {
            imageProxy.close()
        }
    }

    private fun showManualInputDialog() {
        AppDialog.input(
            context = this,
            title = getString(R.string.owner_scan_manual_dialog_title),
            hint = getString(R.string.owner_scan_manual_dialog_hint),
            positiveText = getString(R.string.owner_scan_manual_dialog_btn_confirm),
            negativeText = getString(R.string.owner_scan_manual_dialog_btn_cancel),
            onSubmit = { code ->
                isScanningActive = false
                viewModel.processTicket(code)
            }
        )
    }

    private fun showScanResult(result: com.ute.quanlydatban.viewmodel.OwnerTicketScanResult) {
        viewModel.loadTicketTable(result.booking) { tableResult ->
            if (isFinishing || isDestroyed) return@loadTicketTable
            val table = tableResult.getOrNull()
            val tableName = table?.name?.takeIf { it.isNotBlank() } ?: result.booking.tableId
            if (result.wasAlreadyServing) {
                showAlreadyServingDialog(result.booking.id, tableName)
            } else if (table != null && table.floor > 0) {
                showServingStartedDialog(
                    getString(R.string.owner_scan_success_dialog_msg, tableName, table.floor)
                )
            } else {
                showServingStartedDialog(
                    getString(R.string.owner_scan_success_dialog_msg_fallback, tableName)
                )
            }
        }
    }

    private fun showServingStartedDialog(message: String) {
        AppDialog.success(
            context = this,
            message = message,
            buttonText = getString(R.string.owner_scan_success_btn_continue),
            negativeText = getString(R.string.owner_scan_success_btn_done),
            cancelable = false,
            onClick = {
                viewModel.clearScanMessages()
                isScanningActive = true
            },
            onNegative = { finish() }
        )
    }

    private fun showAlreadyServingDialog(bookingId: String, tableName: String) {
        AppDialog.info(
            context = this,
            title = getString(R.string.owner_table_dialog_title, tableName),
            message = getString(R.string.owner_scan_already_serving_msg, tableName),
            positiveText = getString(R.string.owner_scan_already_serving_btn_checkout),
            negativeText = getString(R.string.owner_scan_already_serving_btn_close),
            cancelable = false,
            onPositive = {
                startActivity(Intent(this, OwnerCheckoutActivity::class.java).apply {
                    putExtra(OwnerCheckoutActivity.EXTRA_BOOKING_ID, bookingId)
                })
                finish()
            },
            onNegative = {
                viewModel.clearScanMessages()
                isScanningActive = true
            }
        )
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor?.shutdown()
        barcodeScanner.close()
    }
}
