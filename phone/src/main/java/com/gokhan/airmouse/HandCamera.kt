package com.gokhan.airmouse

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import com.gokhan.airmouse.core.Hid
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker

/**
 * Ön kamera + el takibi. Görüntü kaydedilmez, telefonda işlenir.
 * Önizleme 3:4 oranında çizilir, üstüne elin eklem noktaları gösterilir.
 */
@SuppressLint("ViewConstructor", "MissingPermission")
class HandCamera(
    context: Context,
    private var onPhone: Boolean,
    private val message: (String) -> Unit
) :
    FrameLayout(context), TextureView.SurfaceTextureListener {

    private val main = Handler(Looper.getMainLooper())
    private val preview = TextureView(context)
    private val gestures = HandGestures(context, onPhone) {
        message(it)
        if (onPhone) AirMouseService.instance?.showInfo(it)
    }
    private var points: List<Pair<Float, Float>> = emptyList()
    private val dots = object : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GREEN }
        override fun onDraw(canvas: Canvas) {
            points.forEachIndexed { i, p ->
                val tip = i == 4 || i == 8
                paint.color = if (tip) Color.YELLOW else Color.GREEN
                canvas.drawCircle(p.first * width, p.second * height, if (tip) 14f else 8f, paint)
            }
        }
    }

    private var landmarker: HandLandmarker? = null
    private var camera: CameraDevice? = null
    private var running = false

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            val detector = landmarker
            if (detector != null && preview.isAvailable) {
                preview.getBitmap(360, 480)?.let {
                    detector.detectAsync(BitmapImageBuilder(it).build(), SystemClock.uptimeMillis())
                }
            }
            main.postDelayed(this, 40)
        }
    }

    init {
        preview.surfaceTextureListener = this
        addView(preview, LayoutParams(-1, -1))
        addView(dots, LayoutParams(-1, -1))
    }

    /** Görüntü yamulmasın diye her zaman 3:4. */
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val maxW = MeasureSpec.getSize(widthSpec)
        val maxH = MeasureSpec.getSize(heightSpec)
        var w = maxW
        var h = maxW * 4 / 3
        if (h > maxH) {
            h = maxH
            w = maxH * 3 / 4
        }
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        try {
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setResultListener { result, _ ->
                    val hand = result.landmarks().firstOrNull()?.map { it.x() to it.y() }
                    main.post {
                        if (!running) return@post
                        points = hand ?: emptyList()
                        dots.invalidate()
                        if (onPhone && hand != null) AirMouseService.instance?.showCursor()
                        gestures.update(hand)
                    }
                }
                .setErrorListener { e -> main.post { message("El takibi hatası: ${e.message}") } }
                .build()
            landmarker = HandLandmarker.createFromOptions(context, options)
            running = true
            // Bilgisayar bağlı değilse imleç bu telefonun ekranında gezer
            if (onPhone) Hid.useRelay("Kamera: bu telefon") { id, data ->
                AirMouseService.instance?.handle(byteArrayOf(id.toByte()) + data)
            }
            openCamera(surface)
            main.post(frame)
        } catch (e: Exception) {
            message("Kamera başlatılamadı: ${e.message}")
        }
    }

    private fun openCamera(texture: SurfaceTexture) {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                CameraCharacteristics.LENS_FACING_FRONT
        } ?: return message("Ön kamera bulunamadı")
        texture.setDefaultBufferSize(640, 480)
        val surface = Surface(texture)
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(device: CameraDevice) {
                if (!running) return device.close()
                camera = device
                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                request.addTarget(surface)
                @Suppress("DEPRECATION")
                device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (camera != null) session.setRepeatingRequest(request.build(), null, main)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        message("Kamera ayarlanamadı")
                    }
                }, main)
            }

            override fun onDisconnected(device: CameraDevice) {
                device.close()
                camera = null
            }

            override fun onError(device: CameraDevice, error: Int) {
                device.close()
                camera = null
                message("Kamera hatası: $error")
            }
        }, main)
    }

    fun stop() {
        running = false
        main.removeCallbacks(frame)
        camera?.close()
        camera = null
        landmarker?.close()
        landmarker = null
        gestures.reset()
        points = emptyList()
        if (onPhone) {
            onPhone = false
            Hid.disconnect()
            AirMouseService.instance?.hideAll()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stop()
        return true
    }
}
