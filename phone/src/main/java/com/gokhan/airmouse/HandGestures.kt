package com.gokhan.airmouse

import android.content.Context
import android.os.SystemClock
import com.gokhan.airmouse.core.Hid
import com.gokhan.airmouse.core.Keys
import com.gokhan.airmouse.core.Prefs
import kotlin.math.abs
import kotlin.math.hypot

/**
 * MediaPipe'ın 21 el noktasını fare hareketlerine çevirir.
 * 0 bilek, 4 baş parmak, 8 işaret, 12 orta, 16 yüzük, 20 serçe ucu.
 */
class HandGestures(
    context: Context,
    private val onPhone: Boolean = false,
    private val message: (String) -> Unit
) {
    private enum class Pose { YOK, IMLEC, SOL, SAG, CIFT, KAYDIR, ZOOM, DUR, BEGEN, GERI }

    private val prefs = Prefs(context)
    private var pose = Pose.YOK
    private var candidate = Pose.YOK
    private var frames = 0
    private var poseStart = 0L
    private var lastX = 0f
    private var lastY = 0f
    private var hasLast = false
    private var smoothX = 0f
    private var smoothY = 0f
    private var zoomLast = 0f
    private var zoomSum = 0f
    private var liked = false
    private var lastPoint = 0
    private var lastSwipe = 0L
    private var lastTime = 0L

    fun reset() {
        if (pose == Pose.SOL) Hid.release(Hid.LEFT)
        pose = Pose.YOK
        candidate = Pose.YOK
        hasLast = false
    }

    fun update(hand: List<Pair<Float, Float>>?) {
        if (hand == null || hand.size < 21) {
            reset()
            message("Elini kameraya göster")
            return
        }
        // Görüntü 3:4 olduğu için x 0.75 ile ölçeklenir
        fun x(i: Int) = hand[i].first * 0.75f
        fun y(i: Int) = hand[i].second
        fun d(a: Int, b: Int) = hypot(x(a) - x(b), y(a) - y(b))
        val size = d(0, 9).coerceAtLeast(0.02f)
        fun open(tip: Int) = d(tip, 0) > d(tip - 2, 0) * 1.1f

        val middle = open(12)
        val ring = open(16)
        val pinky = open(20)
        val folded = !middle && !ring && !pinky
        val thumbIndex = d(4, 8) / size
        // Basılıyken bırakma eşiği daha geniş: titremede tık kopmasın
        fun touching(tip: Int, held: Boolean) = d(4, tip) / size < if (held) 0.45f else 0.27f

        val now = SystemClock.uptimeMillis()
        val seen = when {
            folded && d(4, 5) / size > 0.9f && y(4) < y(5) - size * 0.5f && d(8, 0) < d(5, 0) * 1.2f -> Pose.BEGEN
            // Baş + işaret birleşti (diğer parmaklar açık ya da kapalı olabilir)
            touching(8, pose == Pose.SOL) && d(8, 0) > d(5, 0) * (if (pose == Pose.SOL) 1.0f else 1.15f) -> Pose.SOL
            folded && d(8, 0) < d(5, 0) * 1.1f -> Pose.DUR
            // Baş + işaret + serçe açık: yakınlaştırma
            pinky && !middle && !ring && (pose == Pose.ZOOM || (open(8) && thumbIndex > 0.7f)) -> Pose.ZOOM
            pinky && !middle && !ring && !open(8) -> Pose.GERI
            !folded && touching(12, pose == Pose.SAG) -> Pose.SAG
            !folded && touching(16, pose == Pose.CIFT) -> Pose.CIFT
            open(8) && middle && !ring && !pinky -> Pose.KAYDIR
            else -> Pose.IMLEC
        }

        // Yanlış algılamaya karşı: yeni hareket 2 kare üst üste görülmeli
        if (seen == candidate) frames++ else {
            candidate = seen
            frames = 1
        }
        if (frames >= 2 && candidate != pose) change(candidate, now)

        // İmleç işaret parmağının ucunu izler; tık/sürükleme sırasında kökünü
        val point = if (pose == Pose.IMLEC) 8 else 5
        if (point != lastPoint) hasLast = false
        lastPoint = point
        val px = x(point)
        val py = y(point)
        val dt = ((now - lastTime) / 1000f).coerceIn(0.01f, 0.2f)
        lastTime = now
        var dx = if (hasLast) px - lastX else 0f
        var dy = if (hasLast) py - lastY else 0f
        lastX = px
        lastY = py
        hasLast = true
        if (prefs.bool("kameraTers", false)) dx = -dx
        smoothX += 0.55f * (dx - smoothX)
        smoothY += 0.55f * (dy - smoothY)
        val still = abs(smoothX) < 0.0025f && abs(smoothY) < 0.0025f

        // Açık elle çok hızlı savurma
        val openHand = open(8) && middle && ring && pinky
        if ((onPhone || prefs.bool("elSavurma", false)) && openHand && pose == Pose.IMLEC && now - lastSwipe > 900) {
            val vx = dx / dt
            val vy = dy / dt
            if (abs(vx) > 1.6f || abs(vy) > 1.8f) {
                lastSwipe = now
                if (abs(vx) > abs(vy)) Hid.key(if ((vx > 0) != onPhone) Keys.RIGHT else Keys.LEFT)
                else if (vy < 0) Hid.key(Keys.TAB, Keys.WIN)
                else Hid.key(Keys.letter('d'), Keys.WIN)
                message("Savurma")
                return
            }
        }
        if (now - lastSwipe < 400) return

        val gain = 2400f * prefs.float("kameraHiz", 1f)
        when (pose) {
            // Tık anında titreme imleci kaçırmasın diye sürükleme kısa gecikmeyle başlar
            // Parmaklar birbirine yaklaşırken imleç donar, tık hedefe isabet eder
            Pose.IMLEC -> if (!still && thumbIndex > 0.5f) Hid.move(smoothX * gain, smoothY * gain)
            Pose.SOL -> if (!still && now - poseStart > 300) Hid.move(smoothX * gain, smoothY * gain)
            Pose.KAYDIR -> if (!still) {
                // Telefonda içerik eli takip eder
                val way = if (onPhone) -1f else 1f
                Hid.scroll(-smoothY * 40f * way, smoothX * 40f * way)
            }
            Pose.ZOOM -> {
                if (zoomLast < 0f) zoomLast = thumbIndex
                zoomSum += thumbIndex - zoomLast
                zoomLast = thumbIndex
                if (abs(zoomSum) > 0.18f) {
                    Hid.modifier(Keys.CTRL)
                    Hid.scroll(if (zoomSum > 0) 1f else -1f)
                    Hid.modifier(0)
                    zoomSum = 0f
                }
            }
            Pose.BEGEN -> if (!liked && now - poseStart > 800) {
                liked = true
                Hid.media(0xCD)
                message("👍 Oynat / duraklat")
            }
            Pose.GERI -> if (!liked && now - poseStart > 600) {
                liked = true
                Hid.media(0x224)
                message("Geri")
            }
            else -> {}
        }
    }

    private fun change(next: Pose, now: Long) {
        if (pose == Pose.SOL) Hid.release(Hid.LEFT)
        pose = next
        poseStart = now
        liked = false
        when (next) {
            Pose.SOL -> Hid.press(Hid.LEFT)
            Pose.SAG -> Hid.click(Hid.RIGHT)
            Pose.CIFT -> Hid.doubleClick()
            Pose.ZOOM -> {
                zoomSum = 0f
                zoomLast = -1f
            }
            else -> {}
        }
        message(
            when (next) {
                Pose.IMLEC -> "☝ İmleç"
                Pose.SOL -> "👌 Sol tık (tutarsan sürükler)"
                Pose.SAG -> "Sağ tık"
                Pose.CIFT -> "Çift tık"
                Pose.KAYDIR -> "✌ Kaydırma"
                Pose.ZOOM -> "🤟 Yakınlaştır / uzaklaştır"
                Pose.DUR -> "✊ Duraklatıldı"
                Pose.BEGEN -> "👍 Bekle…"
                Pose.GERI -> "🤙 Serçe parmak: geri…"
                Pose.YOK -> ""
            }
        )
    }
}
