package com.gokhan.airmouse.core

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

/** Dizüstü touchpad'i gibi çok parmaklı yüzey. */
@SuppressLint("ViewConstructor")
class TouchPad(context: Context, private val hint: String, fill: Int, private val ink: Int) : View(context) {
    private val prefs = Prefs(context)
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textAlign = Paint.Align.CENTER }

    private var lastX = 0f
    private var lastY = 0f
    private var lastSpan = 0f
    private var downTime = 0L
    private var lastTapTime = 0L
    private var travel = 0f
    private var startX = 0f
    private var startY = 0f
    private var fingers = 0
    private var dragging = false
    private var tapDrag = false
    private var edge = false
    private var pinchSum = 0f
    private var swiped = false

    private val longPress = Runnable {
        if (fingers == 1 && travel < 8 * density) startDrag()
    }

    init {
        setBackgroundColor(fill)
    }

    private fun startDrag() {
        dragging = true
        Hid.press(Hid.LEFT)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        paint.textSize = 13 * density
        paint.alpha = 150
        canvas.drawText(if (dragging) "SÜRÜKLENİYOR" else hint, width / 2f, height / 2f, paint)
        if (prefs.bool("kenarKaydirma", true)) {
            paint.alpha = 50
            canvas.drawRect(width - 3 * density, height * 0.15f, width.toFloat(), height * 0.85f, paint)
        }
    }

    private fun centerX(e: MotionEvent) = (0 until e.pointerCount).map { e.getX(it) }.average().toFloat()
    private fun centerY(e: MotionEvent) = (0 until e.pointerCount).map { e.getY(it) }.average().toFloat()
    private fun span(e: MotionEvent) =
        if (e.pointerCount < 2) 0f else hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

    private fun rebase(e: MotionEvent, skip: Int = -1) {
        val keep = (0 until e.pointerCount).filter { it != skip }
        lastX = keep.map { e.getX(it) }.average().toFloat()
        lastY = keep.map { e.getY(it) }.average().toFloat()
        lastSpan = span(e)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                rebase(e)
                startX = lastX; startY = lastY
                downTime = e.eventTime
                travel = 0f; pinchSum = 0f; swiped = false
                fingers = 1
                edge = prefs.bool("kenarKaydirma", true) && e.x > width - 32 * density
                tapDrag = e.eventTime - lastTapTime < 250
                postDelayed(longPress, 550)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                fingers = maxOf(fingers, e.pointerCount)
                removeCallbacks(longPress)
                rebase(e)
                startX = lastX; startY = lastY
            }
            MotionEvent.ACTION_POINTER_UP -> rebase(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> onMove(e)
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                val tap = e.eventTime - downTime < 260 && travel < 12 * density
                if (dragging) {
                    Hid.release(Hid.LEFT)
                    dragging = false
                    invalidate()
                } else if (tap && prefs.bool("dokunTikla", true)) {
                    when (fingers) {
                        1 -> { Hid.click(Hid.LEFT); lastTapTime = e.eventTime }
                        2 -> Hid.click(Hid.RIGHT)
                        else -> Hid.click(Hid.MIDDLE)
                    }
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                }
                fingers = 0
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (dragging) Hid.release(Hid.LEFT)
                dragging = false
                fingers = 0
            }
        }
        return true
    }

    private fun onMove(e: MotionEvent) {
        val x = centerX(e)
        val y = centerY(e)
        val dx = (x - lastX) / density
        val dy = (y - lastY) / density
        lastX = x; lastY = y
        travel += hypot(dx, dy) * density

        val scrollSpeed = prefs.float("kaydirmaHizi", 1f) * if (prefs.bool("dogalKaydirma", false)) -1f else 1f
        when {
            e.pointerCount >= 3 -> {
                // Üç parmak: pencere değiştir / görev görünümü / masaüstü
                val sx = (x - startX) / density
                val sy = (y - startY) / density
                if (!swiped && (abs(sx) > 60 || abs(sy) > 60)) {
                    swiped = true
                    if (abs(sx) > abs(sy)) Hid.key(Keys.TAB, if (sx > 0) Keys.ALT else Keys.ALT or Keys.SHIFT)
                    else if (sy < 0) Hid.key(Keys.TAB, Keys.WIN)
                    else Hid.key(Keys.letter('d'), Keys.WIN)
                }
            }
            e.pointerCount == 2 -> {
                val s = span(e)
                val ds = (s - lastSpan) / density
                lastSpan = s
                if (prefs.bool("yakinlastirma", true) && abs(ds) > 1.5f && abs(ds) > hypot(dx, dy) * 1.5f) {
                    pinchSum += ds
                    if (abs(pinchSum) > 30) {
                        Hid.modifier(Keys.CTRL)
                        Hid.scroll(if (pinchSum > 0) 1f else -1f)
                        postDelayed({ Hid.modifier(0) }, 30)
                        pinchSum = 0f
                    }
                } else Hid.scroll(dy * scrollSpeed / 12f, -dx * scrollSpeed / 12f)
            }
            fingers == 1 && edge -> Hid.scroll(-dy * scrollSpeed / 10f)
            fingers == 1 -> {
                if (tapDrag && !dragging && travel > 8 * density) startDrag()
                val gain = prefs.float("padHiz", 1.6f) * (1f + prefs.float("ivme", 0.4f) * hypot(dx, dy) / 4f)
                Hid.move(dx * gain, dy * gain)
            }
        }
    }
}
