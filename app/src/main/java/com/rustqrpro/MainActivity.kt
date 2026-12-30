
package com.rustqrpro

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    companion object {
        init {
            System.loadLibrary("qr_engine")
        }
    }

    private external fun nativeValidateUrl(input: String): Boolean
    private lateinit var previewView: PreviewView
    private lateinit var resultText: TextView
    private lateinit var torchButton: Button

    private lateinit var scanner: BarcodeScanner
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val processing = AtomicBoolean(false)

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera()
            else resultText.text = "Camera permission is required."
        }

    private var camera: Camera? = null
    private var torchEnabled = false
    private var lastScannedValue = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        scanner = BarcodeScanning.getClient(
            com.google.mlkit.vision.barcode.BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )

        createInterface()

        if (hasCameraPermission()) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun createInterface() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
            setBackgroundColor(0xFF101820.toInt())
        }

        val title = TextView(this).apply {
            text = "RustQR Pro"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
        }

        val subtitle = TextView(this).apply {
            text = "Professional QR Scanner"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0xFFB0BEC5.toInt())
        }

        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }

        resultText = TextView(this).apply {
            text = "Point your camera at a QR code"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(12, 20, 12, 20)
        }

        torchButton = Button(this).apply {
            text = "Turn Flashlight ON"
            setOnClickListener { toggleTorch() }
        }

        val historyButton = Button(this).apply {
            text = "Scan History"
            isEnabled = false
            setOnClickListener {
                // History screen will be implemented in the next stage.
            }
        }

        val galleryButton = Button(this).apply {
            text = "Scan from Gallery"
            isEnabled = false
            setOnClickListener {
                // Gallery scanning will be implemented in the next stage.
            }
        }

        root.addView(title)
        root.addView(subtitle)

        root.addView(
            previewView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = 16
                bottomMargin = 12
            }
        )

        root.addView(resultText)
        root.addView(torchButton)
        root.addView(galleryButton)
        root.addView(historyButton)

        setContentView(root)
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun startCamera() {
        val cameraProviderFuture =
            ProcessCameraProvider.getInstance(this)

        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()

                val preview = Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(
                        ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
                    )
                    .build()

                analysis.setAnalyzer(cameraExecutor) { imageProxy ->

                    val mediaImage = imageProxy.image

                    if (mediaImage == null ||
                        !processing.compareAndSet(false, true)
                    ) {
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    val image = InputImage.fromMediaImage(
                        mediaImage,
                        imageProxy.imageInfo.rotationDegrees
                    )

                    scanner.process(image)
                        .addOnSuccessListener { barcodes ->
                            val value = barcodes
                                .firstOrNull { it.rawValue != null }
                                ?.rawValue

                            if (value != null &&
                                value != lastScannedValue
                            ) {
                                lastScannedValue = value

                                runOnUiThread {
                                    handleScannedValue(value)
                                }
                            }
                        }
                        .addOnCompleteListener {
                            imageProxy.close()
                            processing.set(false)
                        }
                }

                cameraProvider.unbindAll()

                camera = cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )

            } catch (exception: Exception) {
                resultText.text =
                    "Camera error: ${exception.message}"
            }

        }, ContextCompat.getMainExecutor(this))
    }


    private fun handleScannedValue(value: String) {
        val uri = Uri.parse(value)
        val scheme = uri.scheme?.lowercase()
        val host = uri.host?.lowercase()

       if (!nativeValidateUrl(value)) {
            resultText.text = "QR content:\n$value"
            return
        }

        if (host.isNullOrBlank()) {
            resultText.text = "Invalid web address:\n$value"
            return
        }

        val shortenedDomains = listOf(
            "bit.ly", "tinyurl.com", "t.co",
            "is.gd", "cutt.ly", "shorturl.at"
        )

        val suspicious =
            scheme != "https" ||
            host.startsWith("xn--") ||
            uri.encodedUserInfo != null ||
            host.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}")) ||
            shortenedDomains.any {
                host == it || host.endsWith(".$it")
            }

        if (suspicious) {
            AlertDialog.Builder(this)
                .setTitle("Check this link")
                .setMessage(
                    "This link has one or more warning signs. " +
                    "Only continue if you trust its source.\n\n$value"
                )
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open anyway") { _, _ ->
                    openInBrowser(uri)
                }
                .show()
        } else {
            openInBrowser(uri)
        }
    }

    private fun openInBrowser(uri: Uri) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, uri)
            )
        } catch (e: ActivityNotFoundException) {
            resultText.text = "No browser is available to open this link."
        } catch (e: Exception) {
            resultText.text = "Could not open this link."
        }
    }

    private fun toggleTorch() {
        val currentCamera = camera ?: return

        if (!currentCamera.cameraInfo.hasFlashUnit()) {
            resultText.text = "Flashlight is not available"
            return
        }

        torchEnabled = !torchEnabled
        currentCamera.cameraControl.enableTorch(torchEnabled)

        torchButton.text = if (torchEnabled) {
            "Turn Flashlight OFF"
        } else {
            "Turn Flashlight ON"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scanner.close()
        cameraExecutor.shutdown()
    }
}
