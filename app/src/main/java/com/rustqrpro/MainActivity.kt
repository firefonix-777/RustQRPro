
package com.rustqrpro

import android.Manifest
import androidx.activity.ComponentActivity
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var resultText: TextView
    private lateinit var torchButton: Button

    private lateinit var scanner: BarcodeScanner
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val processing = AtomicBoolean(false)

    private var camera: Camera? = null
    private var torchEnabled = false
    private var lastScannedValue = ""

    companion object {
        private const val CAMERA_PERMISSION_CODE = 100
    }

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
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.CAMERA),
                CAMERA_PERMISSION_CODE
            )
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
                                    resultText.text =
                                        "QR detected:\n$value"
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

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == CAMERA_PERMISSION_CODE) {
            if (hasCameraPermission()) {
                startCamera()
            } else {
                resultText.text = "Camera permission is required."
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scanner.close()
        cameraExecutor.shutdown()
    }
}
