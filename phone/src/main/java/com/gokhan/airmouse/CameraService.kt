package com.gokhan.airmouse

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.gokhan.airmouse.core.Hid
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker

/** Arka planda ön kamerayla el takibi: hareketler BU telefonu kontrol eder. */
@SuppressLint("MissingPermission")
class CameraService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var manager: CameraManager
    private lateinit var gestures: HandGestures
    private var landmarker: HandLandmarker? = null
    private var reader: ImageReader? = null
    private var camera: CameraDevice? = null
    private var cameraId: String? = null
    private var rotation = 270
    private var opening = false
    private var lastFrame = 0L

    /** Başka uygulama kamerayı bırakınca takip kendiliğinden devam eder. */
    private val availability = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(id: String) {
            if (id == cameraId && camera == null) open()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (running) return START_NOT_STICKY
        running = true
        try {
            Hid.useRelay("Kamera: bu telefon kontrol ediliyor") { id, data ->
                AirMouseService.instance?.handle(byteArrayOf(id.toByte()) + data)
            }
            gestures = HandGestures(this, true) { AirMouseService.instance?.showInfo(it) }
            val options = HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                .setRunningMode(RunningMode.LIVE_STREAM)
                .setNumHands(1)
                .setResultListener { result, _ ->
                    val hand = result.landmarks().firstOrNull()?.map { it.x() to it.y() }
                    main.post {
                        if (running) {
                            if (hand != null) AirMouseService.instance?.showCursor()
                            gestures.update(hand)
                        }
                    }
                }
                .setErrorListener { }
                .build()
            landmarker = HandLandmarker.createFromOptions(this, options)
            manager = getSystemService(CameraManager::class.java)
            cameraId = manager.cameraIdList.firstOrNull {
                manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_FRONT
            }
            cameraId?.let {
                rotation = manager.getCameraCharacteristics(it)
                    .get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 270
            }
            reader = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 2).apply {
                setOnImageAvailableListener({ onImage(it) }, main)
            }
            manager.registerAvailabilityCallback(availability, main)
        } catch (e: Exception) {
            AirMouseService.instance?.showInfo("Kamera başlatılamadı: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(
            NotificationChannel("kamera", "Kamera kontrolü", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, CameraService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, "kamera")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("El kontrolü açık")
            .setContentText("Ön kamera elini izliyor")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(2, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else startForeground(2, notification)
    }

    private fun open() {
        val id = cameraId ?: return
        val target = reader?.surface ?: return
        if (opening || !running) return
        opening = true
        try {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    opening = false
                    if (!running) return device.close()
                    camera = device
                    val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                    request.addTarget(target)
                    @Suppress("DEPRECATION")
                    device.createCaptureSession(listOf(target), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            if (camera === device) session.setRepeatingRequest(request.build(), null, main)
                        }

                        override fun onConfigureFailed(session: CameraCaptureSession) {}
                    }, main)
                }

                override fun onDisconnected(device: CameraDevice) {
                    opening = false
                    device.close()
                    camera = null
                    gestures.reset()
                }

                override fun onError(device: CameraDevice, error: Int) = onDisconnected(device)
            }, main)
        } catch (e: Exception) {
            opening = false
        }
    }

    private fun onImage(source: ImageReader) {
        val image = source.acquireLatestImage() ?: return
        image.use {
            val now = SystemClock.uptimeMillis()
            // Ekran kapalıyken pil harcama
            if (now - lastFrame < 50 || !getSystemService(PowerManager::class.java).isInteractive) return
            lastFrame = now
            landmarker?.detectAsync(BitmapImageBuilder(upright(it)).build(), now)
        }
    }

    /** YUV kareyi yarı boyutta, dik ve aynalı renkli görüntüye çevirir. */
    private fun upright(image: Image): Bitmap {
        val w = image.width / 2
        val h = image.height / 2
        val (yp, up, vp) = image.planes
        val pixels = IntArray(w * h)
        for (row in 0 until h) {
            for (col in 0 until w) {
                val y = yp.buffer.get(row * 2 * yp.rowStride + col * 2 * yp.pixelStride).toInt() and 0xFF
                val c = row * up.rowStride + col * up.pixelStride
                val u = (up.buffer.get(c).toInt() and 0xFF) - 128
                val v = (vp.buffer.get(row * vp.rowStride + col * vp.pixelStride).toInt() and 0xFF) - 128
                val r = (y + 1.402f * v).toInt().coerceIn(0, 255)
                val g = (y - 0.344f * u - 0.714f * v).toInt().coerceIn(0, 255)
                val b = (y + 1.772f * u).toInt().coerceIn(0, 255)
                pixels[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val raw = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val matrix = Matrix().apply {
            postRotate(rotation.toFloat())
            postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(raw, 0, 0, w, h, matrix, true)
    }

    override fun onDestroy() {
        if (running) {
            running = false
            if (::manager.isInitialized) manager.unregisterAvailabilityCallback(availability)
            camera?.close()
            camera = null
            reader?.close()
            landmarker?.close()
            if (::gestures.isInitialized) gestures.reset()
            Hid.disconnect()
            AirMouseService.instance?.hideAll()
        }
        super.onDestroy()
    }

    companion object {
        private const val STOP = "durdur"
        var running = false
            private set

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CameraService::class.java).setAction("basla"))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CameraService::class.java))
        }
    }
}
