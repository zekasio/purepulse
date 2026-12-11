package com.zekasio.purepulse.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.zekasio.purepulse.dsp.ProcessorSnapshot
import com.zekasio.purepulse.dsp.PulseSignalProcessor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Camera + Flash PPG engine using CameraX ImageAnalysis on YUV_420_888 frames.
 * Used automatically on devices without a dedicated heart rate sensor, or when forced by user.
 */
class CameraPpgEngine(
    private val context: Context,
    private val processor: PulseSignalProcessor
) {
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var analysisExecutor: ExecutorService? = null
    private var isRunning = false

    fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun start(
        lifecycleOwner: LifecycleOwner,
        onUpdate: (ProcessorSnapshot, String) -> Unit,
        onError: (String) -> Unit
    ) {
        stop()
        isRunning = true
        val executor = Executors.newSingleThreadExecutor()
        analysisExecutor = executor

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            if (!isRunning) return@addListener
            try {
                val provider = providerFuture.get()
                cameraProvider = provider

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(320, 240),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()

                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analysis.setAnalyzer(executor) { imageProxy ->
                    try {
                        processFrame(imageProxy, onUpdate)
                    } finally {
                        imageProxy.close()
                    }
                }

                provider.unbindAll()
                val boundCamera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    analysis
                )
                camera = boundCamera
                if (boundCamera.cameraInfo.hasFlashUnit()) {
                    boundCamera.cameraControl.enableTorch(true)
                }
            } catch (e: Exception) {
                onError("Kamera başlatılamadı: ${e.message ?: "Bilinmeyen hata"}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        isRunning = false
        runCatching {
            camera?.cameraControl?.enableTorch(false)
        }
        runCatching {
            cameraProvider?.unbindAll()
        }
        camera = null
        analysisExecutor?.shutdown()
        analysisExecutor = null
    }

    private fun processFrame(
        image: ImageProxy,
        onUpdate: (ProcessorSnapshot, String) -> Unit
    ) {
        if (!isRunning) return
        val planes = image.planes
        if (planes.size < 3) return

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val width = image.width
        val height = image.height
        val startX = width / 4
        val endX = (width * 3) / 4
        val startY = height / 4
        val endY = (height * 3) / 4

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        var redSum = 0.0
        var greenSum = 0.0
        var pixelCount = 0

        var row = startY
        while (row < endY) {
            val uvRow = row / 2
            var col = startX
            while (col < endX) {
                val yIdx = row * yRowStride + col * yPixelStride
                val uvCol = col / 2
                val uIdx = uvRow * uRowStride + uvCol * uPixelStride
                val vIdx = uvRow * vRowStride + uvCol * vPixelStride

                val y = (yBuf.get(yIdx).toInt() and 0xFF).toDouble()
                val u = (uBuf.get(uIdx).toInt() and 0xFF) - 128.0
                val v = (vBuf.get(vIdx).toInt() and 0xFF) - 128.0

                val r = (y + 1.402 * v).coerceIn(0.0, 255.0)
                val g = (y - 0.344136 * u - 0.714136 * v).coerceIn(0.0, 255.0)

                redSum += r
                greenSum += g
                pixelCount++
                col += 2
            }
            row += 2
        }

        if (pixelCount == 0) return
        val avgRed = redSum / pixelCount
        val avgGreen = greenSum / pixelCount

        // Finger covering lens + torch produces strong red saturation and suppressed green
        val fingerPresent = avgRed > 135.0 && avgRed > (avgGreen * 1.25)
        val snap = processor.addOpticalSample(
            timestampMs = System.currentTimeMillis(),
            intensity = avgRed,
            fingerPresent = fingerPresent,
            invertForAbsorption = true
        )

        val msg = if (!fingerPresent) {
            "Parmağınızı arka kamera ve flaşa hafifçe kapatın"
        } else {
            "Sabit tutun, kamera ile ölçülüyor..."
        }
        onUpdate(snap, msg)
    }
}
