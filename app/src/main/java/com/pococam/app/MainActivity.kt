package com.pococam.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.os.Bundle
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.Surface
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.pococam.app.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    private var flashMode = ImageCapture.FLASH_MODE_OFF
    private var maxRes = false
    private val extModes = mutableListOf(ExtensionMode.NONE)
    private var extIndex = 0
    private var evLower = 0

    private val permission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startCamera() else {
                Toast.makeText(this, "Se necesita permiso de cámara", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    private val orientationListener by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                val r = when (o) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                imageCapture?.targetRotation = r
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupTouch()
        setupButtons()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) startCamera() else permission.launch(Manifest.permission.CAMERA)
    }

    override fun onStart() {
        super.onStart()
        orientationListener.enable()
    }

    override fun onStop() {
        orientationListener.disable()
        super.onStop()
    }

    private fun setupButtons() {
        b.btnShutter.setOnClickListener { takePhoto() }

        b.btnFlash.setOnClickListener {
            flashMode = when (flashMode) {
                ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                else -> ImageCapture.FLASH_MODE_OFF
            }
            imageCapture?.flashMode = flashMode
            b.btnFlash.text = when (flashMode) {
                ImageCapture.FLASH_MODE_AUTO -> "Flash: auto"
                ImageCapture.FLASH_MODE_ON -> "Flash: on"
                else -> "Flash: off"
            }
        }

        b.btnRes.setOnClickListener {
            maxRes = !maxRes
            bindUseCases()
        }

        b.btnExt.setOnClickListener {
            extIndex = (extIndex + 1) % extModes.size
            bindUseCases()
        }

        b.zoom06.setOnClickListener { setZoom(0.6f) }
        b.zoom1.setOnClickListener { setZoom(1f) }
        b.zoom2.setOnClickListener { setZoom(2f) }

        b.seekExposure.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) camera?.cameraControl?.setExposureCompensationIndex(evLower + p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            cameraProvider = provider
            val extFuture = ExtensionsManager.getInstanceAsync(this, provider)
            extFuture.addListener({
                extensionsManager = extFuture.get()
                detectExtensions()
                bindUseCases()
            }, ContextCompat.getMainExecutor(this))
        }, ContextCompat.getMainExecutor(this))
    }

    private fun detectExtensions() {
        val mgr = extensionsManager ?: return
        extModes.clear()
        extModes.add(ExtensionMode.NONE)
        for (m in listOf(ExtensionMode.HDR, ExtensionMode.NIGHT, ExtensionMode.AUTO)) {
            if (mgr.isExtensionAvailable(CameraSelector.DEFAULT_BACK_CAMERA, m)) extModes.add(m)
        }
        extIndex = 0
        b.btnExt.isVisible = extModes.size > 1
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindUseCases() {
        val provider = cameraProvider ?: return
        provider.unbindAll()

        val extMode = extModes.getOrElse(extIndex) { ExtensionMode.NONE }
        var selector = CameraSelector.DEFAULT_BACK_CAMERA
        if (extMode != ExtensionMode.NONE) {
            selector = extensionsManager!!.getExtensionEnabledCameraSelector(selector, extMode)
        }
        b.btnExt.text = when (extMode) {
            ExtensionMode.HDR -> "HDR"
            ExtensionMode.NIGHT -> "Noche"
            ExtensionMode.AUTO -> "Auto IA"
            else -> "Normal"
        }

        val preview = Preview.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .build()
            )
            .build()
            .also { it.setSurfaceProvider(b.viewFinder.surfaceProvider) }

        // Normal: ~16 MP (binning 4-en-1 del sensor de 64 MP = mejor luz y menos ruido, mas rapido).
        // MAX: la resolucion mas alta que exponga el telefono.
        val resBuilder = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        if (maxRes) {
            resBuilder
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
        } else {
            resBuilder.setResolutionStrategy(
                ResolutionStrategy(
                    android.util.Size(4608, 3456),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                )
            )
        }

        val icBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(resBuilder.build())
            .setFlashMode(flashMode)
            .setJpegQuality(100)

        // Maxima calidad del procesado del ISP (si el fabricante lo respeta).
        if (extMode == ExtensionMode.NONE) {
            Camera2Interop.Extender(icBuilder).apply {
                setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                )
                setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY
                )
                setCaptureRequestOption(
                    CaptureRequest.HOT_PIXEL_MODE, CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY
                )
                setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                )
                setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE, CaptureRequest.TONEMAP_MODE_HIGH_QUALITY
                )
                setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
        }

        val ic = icBuilder.build()
        imageCapture = ic

        try {
            val cam = provider.bindToLifecycle(this, selector, preview, ic)
            camera = cam
            onBound(cam, ic)
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo abrir la cámara: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun onBound(cam: Camera, ic: ImageCapture) {
        val es = cam.cameraInfo.exposureState
        if (es.isExposureCompensationSupported) {
            val r = es.exposureCompensationRange
            evLower = r.lower
            b.seekExposure.max = r.upper - r.lower
            b.seekExposure.progress = -r.lower
            b.seekExposure.isVisible = true
            cam.cameraControl.setExposureCompensationIndex(0)
        } else {
            b.seekExposure.isVisible = false
        }

        val zs = cam.cameraInfo.zoomState.value
        b.zoom06.isVisible = (zs?.minZoomRatio ?: 1f) <= 0.65f
        b.zoom2.isVisible = (zs?.maxZoomRatio ?: 1f) >= 2f

        val size = ic.resolutionInfo?.resolution
        b.btnRes.text = if (size != null) {
            "%.0f MP%s".format(size.width * size.height / 1_000_000.0, if (maxRes) " (MAX)" else "")
        } else if (maxRes) "MAX" else "16 MP"
    }

    private fun setZoom(ratio: Float) {
        val cam = camera ?: return
        val zs = cam.cameraInfo.zoomState.value ?: return
        cam.cameraControl.setZoomRatio(ratio.coerceIn(zs.minZoomRatio, zs.maxZoomRatio))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch() {
        val scale = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val c = camera ?: return true
                val z = c.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                c.cameraControl.setZoomRatio(z * d.scaleFactor)
                return true
            }
        })
        val tap = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                focusAt(e.x, e.y)
                return true
            }
        })
        b.viewFinder.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            if (!scale.isInProgress) tap.onTouchEvent(e)
            true
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        val point = b.viewFinder.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE or FocusMeteringAction.FLAG_AWB
        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        cam.cameraControl.startFocusAndMetering(action)

        b.focusRing.apply {
            translationX = x - width / 2f
            translationY = y - height / 2f
            animate().cancel()
            alpha = 1f
            animate().alpha(0f).setStartDelay(900).setDuration(400).start()
        }
    }

    private fun takePhoto() {
        val ic = imageCapture ?: return
        val name = "POCO_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/PocoCam")
        }
        val opts = ImageCapture.OutputFileOptions.Builder(
            contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()

        b.btnShutter.isEnabled = false
        ic.takePicture(opts, ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) {
                    b.btnShutter.isEnabled = true
                    Toast.makeText(this@MainActivity, "Guardada en Pictures/PocoCam", Toast.LENGTH_SHORT).show()
                }

                override fun onError(e: ImageCaptureException) {
                    b.btnShutter.isEnabled = true
                    Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            })
    }
}
