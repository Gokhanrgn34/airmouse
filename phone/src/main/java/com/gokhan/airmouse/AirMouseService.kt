package com.gokhan.airmouse

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Saatten gelen komutları bu telefonda uygular: ekranda imleç gösterir,
 * dokunma ve kaydırma yapar. Ekran içeriğini okumaz.
 */
class AirMouseService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var windows: WindowManager
    private var cursor: View? = null
    private val place = WindowManager.LayoutParams(
        64, 64, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private var x = 500f
    private var y = 1000f
    private var width = 1080f
    private var height = 2400f
    private var buttons = 0
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var wheel = 0
    private var pan = 0
    private var scrollBusyUntil = 0L
    private val hide = Runnable { removeCursor() }

    override fun onServiceConnected() {
        windows = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        instance = this
    }

    override fun onDestroy() {
        instance = null
        hideAll()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private var modifiers = 0
    private var info: TextView? = null
    private val hideInfo = Runnable { removeInfo() }

    /** İlk bayt rapor türü (1 fare, 2 klavye, 3 medya), gerisi HID raporu. */
    fun handle(d: ByteArray) {
        if (d.isEmpty()) return
        when (d[0].toInt()) {
            1 -> if (d.size >= 8) mouse(d)
            2 -> if (d.size >= 4) {
                modifiers = d[1].toInt()
                key(d[3].toInt())
            }
            3 -> if (d.size >= 3) media((d[1].toInt() and 0xFF) or ((d[2].toInt() and 0xFF) shl 8))
        }
    }

    /** Ekranın üstünde algılanan hareketi gösterir. */
    fun showInfo(text: String) {
        main.removeCallbacks(hideInfo)
        main.postDelayed(hideInfo, 2500)
        info?.let {
            if (it.text != text) it.text = text
            return
        }
        val view = TextView(this)
        view.text = text
        view.setTextColor(Color.WHITE)
        view.setBackgroundColor(0xB0000000.toInt())
        view.setPadding(24, 8, 24, 8)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        params.y = 80
        windows.addView(view, params)
        info = view
    }

    private fun removeInfo() {
        info?.let { windows.removeView(it) }
        info = null
    }

    fun hideAll() {
        removeCursor()
        removeInfo()
    }

    /** Ctrl + tekerlek = iki parmakla yakınlaştırma. */
    private fun zoom(inward: Boolean) {
        val cx = x.coerceIn(width * 0.3f, width * 0.7f)
        val cy = y.coerceIn(height * 0.3f, height * 0.7f)
        val from = width * if (inward) 0.08f else 0.24f
        val to = width * if (inward) 0.24f else 0.08f
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path(cx - from, cy, cx - to, cy), 0, 200))
            .addStroke(GestureDescription.StrokeDescription(path(cx + from, cy, cx + to, cy), 0, 200))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun mouse(d: ByteArray) {
        val pressed = d[1].toInt()
        val dx = ((d[3].toInt() shl 8) or (d[2].toInt() and 0xFF)).toShort().toInt()
        val dy = ((d[5].toInt() shl 8) or (d[4].toInt() and 0xFF)).toShort().toInt()
        showCursor()
        x = (x + dx * 1.6f).coerceIn(0f, width - 1)
        y = (y + dy * 1.6f).coerceIn(0f, height - 1)
        moveCursor()

        fun went(bit: Int) = pressed and bit != 0 && buttons and bit == 0
        if (went(1)) {
            downX = x
            downY = y
            downTime = SystemClock.uptimeMillis()
        }
        if (pressed and 1 == 0 && buttons and 1 != 0) release()
        if (went(2)) press(x, y, 700)
        if (went(4)) performGlobalAction(GLOBAL_ACTION_HOME)
        buttons = pressed

        if (modifiers and 1 != 0 && d[6].toInt() != 0) {
            zoom(d[6] > 0)
            return
        }
        wheel += d[6].toInt()
        pan += d[7].toInt()
        if ((wheel != 0 || pan != 0) && SystemClock.uptimeMillis() > scrollBusyUntil) {
            val sx = x.coerceIn(width * 0.2f, width * 0.8f)
            val sy = y.coerceIn(height * 0.25f, height * 0.75f)
            swipe(
                sx, sy,
                sx - pan.coerceIn(-5, 5) * width * 0.08f,
                sy + wheel.coerceIn(-5, 5) * height * 0.05f, 180
            )
            wheel = 0
            pan = 0
            scrollBusyUntil = SystemClock.uptimeMillis() + 220
        }
    }

    /** Sol tuş bırakıldı: kısa ise dokun, uzun ise bas-tut, hareket varsa kaydır/sürükle. */
    private fun release() {
        val held = SystemClock.uptimeMillis() - downTime
        val moved = hypot(x - downX, y - downY) > 40
        when {
            !moved -> press(downX, downY, if (held > 600) 700 else 60)
            held > 600 -> drag(downX, downY, x, y)
            else -> swipe(downX, downY, x, y, 300)
        }
    }

    private fun path(fromX: Float, fromY: Float, toX: Float, toY: Float) = Path().apply {
        moveTo(fromX.coerceIn(0f, width - 1), fromY.coerceIn(0f, height - 1))
        if (abs(toX - fromX) + abs(toY - fromY) > 0) {
            lineTo(toX.coerceIn(0f, width - 1), toY.coerceIn(0f, height - 1))
        }
    }

    private fun gesture(stroke: GestureDescription.StrokeDescription, done: GestureResultCallback? = null) {
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), done, null)
    }

    private fun press(px: Float, py: Float, ms: Long) =
        gesture(GestureDescription.StrokeDescription(path(px, py, px, py), 0, ms))

    private fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float, ms: Long) =
        gesture(GestureDescription.StrokeDescription(path(fromX, fromY, toX, toY), 0, ms))

    /** Simge sürüklemek için: önce basılı bekle, sonra parmağı kaldırmadan taşı. */
    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val hold = GestureDescription.StrokeDescription(path(fromX, fromY, fromX, fromY), 0, 700, true)
        gesture(hold, object : GestureResultCallback() {
            override fun onCompleted(description: GestureDescription?) {
                gesture(hold.continueStroke(path(fromX, fromY, toX, toY), 0, 500, false))
            }
        })
    }

    private fun key(code: Int) {
        if (code != 0 && modifiers and 8 != 0) {
            if (code == 0x2B) performGlobalAction(GLOBAL_ACTION_RECENTS)
            if (code == 0x07) performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }
        when (code) {
            0x4E, 0x4F -> swipe(width * 0.8f, height / 2, width * 0.2f, height / 2, 200) // sonraki
            0x4B, 0x50 -> swipe(width * 0.2f, height / 2, width * 0.8f, height / 2, 200) // önceki
            0x29 -> performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun media(usage: Int) {
        val audio = getSystemService(AudioManager::class.java)
        fun send(code: Int) {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        fun volume(direction: Int) =
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        when (usage) {
            0xCD -> send(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            0xB5 -> send(KeyEvent.KEYCODE_MEDIA_NEXT)
            0xB6 -> send(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            0xE9 -> volume(AudioManager.ADJUST_RAISE)
            0xEA -> volume(AudioManager.ADJUST_LOWER)
            0xE2 -> volume(AudioManager.ADJUST_TOGGLE_MUTE)
            0x224 -> performGlobalAction(GLOBAL_ACTION_BACK)
            0x223 -> performGlobalAction(GLOBAL_ACTION_HOME)
            0x30 -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }
    }

    @Suppress("DEPRECATION")
    private fun measure() {
        val m = DisplayMetrics()
        windows.defaultDisplay.getRealMetrics(m)
        width = m.widthPixels.toFloat()
        height = m.heightPixels.toFloat()
    }

    fun showCursor() {
        if (!::windows.isInitialized) return
        main.removeCallbacks(hide)
        main.postDelayed(hide, 10_000)
        if (cursor != null) return
        measure()
        val view = object : View(this) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) {
                paint.color = Color.WHITE
                canvas.drawCircle(32f, 32f, 28f, paint)
                paint.color = 0xFF0284C7.toInt()
                canvas.drawCircle(32f, 32f, 21f, paint)
            }
        }
        place.x = x.toInt() - 32
        place.y = y.toInt() - 32
        windows.addView(view, place)
        cursor = view
    }

    private fun moveCursor() {
        place.x = x.toInt() - 32
        place.y = y.toInt() - 32
        cursor?.let { windows.updateViewLayout(it, place) }
    }

    private fun removeCursor() {
        cursor?.let { windows.removeView(it) }
        cursor = null
    }

    companion object {
        var instance: AirMouseService? = null
            private set
    }
}
