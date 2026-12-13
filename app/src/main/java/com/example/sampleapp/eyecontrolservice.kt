
package com.example.sampleapp

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import java.io.File
import java.util.concurrent.Executors

class EyeControlService : AccessibilityService(), LifecycleOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private lateinit var windowManager: WindowManager
    private lateinit var cursorView: View
    private lateinit var cursorParams: WindowManager.LayoutParams
    private var faceLandmarker: FaceLandmarker? = null

    private var cursorX = 500f
    private var cursorY = 1000f
    private var blinkStartTime = 0L
    private var lastActionTime = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        setupFloatingCursor()
        setupEyeTracker()
    }

    private fun setupFloatingCursor() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        cursorView = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.RED)
                setStroke(4, Color.WHITE)
            }
        }
        cursorParams = WindowManager.LayoutParams(
            45, 45,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = cursorX.toInt()
            y = cursorY.toInt()
        }
        windowManager.addView(cursorView, cursorParams)
    }

    private fun setupEyeTracker() {
        val modelFile = File(filesDir, "face_landmarker.task")
        if (!modelFile.exists()) return

        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(modelFile.absolutePath).build())
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setOutputFaceBlendshapes(true)
            .setResultListener { result, _ ->
                if (result.faceLandmarks().isNotEmpty()) {
                    val landmarks = result.faceLandmarks()[0]
                    // Landmark 468 is the left iris center
                    if (landmarks.size > 468) {
                        val iris = landmarks[468]
                        val screenW = resources.displayMetrics.widthPixels
                        val screenH = resources.displayMetrics.heightPixels

                        // Map eye position to screen coordinates (mirrored horizontally)
                        val targetX = (1f - iris.x()) * screenW
                        val targetY = iris.y() * screenH

                        // Smooth cursor movement
                        cursorX += (targetX - cursorX) * 0.25f
                        cursorY += (targetY - cursorY) * 0.25f

                        Handler(Looper.getMainLooper()).post {
                            cursorParams.x = cursorX.toInt()
                            cursorParams.y = cursorY.toInt()
                            windowManager.updateViewLayout(cursorView, cursorParams)
                        }
                    }
                }

                // Check facial expressions (Blendshapes) for Blink = Tap & JawOpen = Scroll
                val blendshapes = result.faceBlendshapes()
                if (blendshapes.isPresent && blendshapes.get().isNotEmpty()) {
                    val categories = blendshapes.get()[0]
                    val blinkLeft = categories.find { it.categoryName() == "eyeBlinkLeft" }?.score() ?: 0f
                    val blinkRight = categories.find { it.categoryName() == "eyeBlinkRight" }?.score() ?: 0f
                    val jawOpen = categories.find { it.categoryName() == "jawOpen" }?.score() ?: 0f
                    val now = System.currentTimeMillis()

                    // Deliberate 0.4s blink triggers a tap at the cursor
                    if (blinkLeft > 0.6f && blinkRight > 0.6f) {
                        if (blinkStartTime == 0L) blinkStartTime = now
                        else if (now - blinkStartTime > 400 && now - lastActionTime > 1200) {
                            performTap(cursorX, cursorY)
                            lastActionTime = now
                            blinkStartTime = 0L
                        }
                    } else {
                        blinkStartTime = 0L
                    }

                    // Opening mouth wide triggers a scroll down
                    if (jawOpen > 0.65f && now - lastActionTime > 1500) {
                        performScrollDown()
                        lastActionTime = now
                    }
                }
            }
            .build()

        faceLandmarker = FaceLandmarker.createFromOptions(this, options)
        startCamera()
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            analysis.setAnalyzer(Executors.newSingleThreadExecutor()) { imageProxy ->
                val bitmap = imageProxy.toBitmap()
                val mpImage = BitmapImageBuilder(bitmap).build()
                faceLandmarker?.detectAsync(mpImage, System.currentTimeMillis())
                imageProxy.close()
            }

            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun performTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun performScrollDown() {
        val w = resources.displayMetrics.widthPixels / 2f
        val h = resources.displayMetrics.heightPixels.toFloat()
        val path = Path().apply {
            moveTo(w, h * 0.75f)
            lineTo(w, h * 0.25f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 300))
            .build()
        dispatchGesture(gesture, null, null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}

