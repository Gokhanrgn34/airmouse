package com.gokhan.airmouse.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Jiroskopla hava faresi + çimdik (işaret-baş parmak vurma) + bilek çevirme.
 * Yer çekimine göre hesaplandığı için cihaz yan dursa da yukarı yukarıdır.
 *
 * forwardAxis: ileriyi gösteren eksen. Telefonda +Y, saatte ön kol yönü (+X / -X).
 */
class Motion(context: Context, private val forwardAxis: () -> FloatArray) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val prefs = Prefs(context)
    private val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val linear = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    var moving = false
    var scrollMode = false
    var onPinch: ((double: Boolean) -> Unit)? = null
    var onTwist: (() -> Unit)? = null

    private val gravity = floatArrayOf(0f, 0f, 9.8f)
    private var smoothX = 0f
    private var smoothY = 0f
    private var lastTime = 0L
    private var gyroSize = 0f
    private var freezeUntil = 0L

    private var spikeStart = 0L
    private var spikeTooStrong = false
    private var lastPinch = 0L
    private var lastTwist = 0L

    private var calibrationLeft = 0
    private val bias = floatArrayOf(prefs.float("sapmaX", 0f), prefs.float("sapmaY", 0f), prefs.float("sapmaZ", 0f))
    private val sum = FloatArray(3)
    private var calibrated: (() -> Unit)? = null

    val available get() = gyro != null

    fun start(pinch: Boolean) {
        stop()
        lastTime = 0L
        gyro?.let { sm.registerListener(this, it, 10_000) }
        gravitySensor?.let { sm.registerListener(this, it, 20_000) }
        if (pinch) linear?.let { sm.registerListener(this, it, 10_000) }
    }

    fun stop() {
        sm.unregisterListener(this)
        moving = false
    }

    /** Cihaz masada sabitken çağrılır: kendi kendine kaymayı siler. */
    fun calibrate(done: () -> Unit) {
        sum.fill(0f)
        calibrationLeft = 150
        calibrated = done
        if (lastTime == 0L) start(false)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY -> e.values.copyInto(gravity, 0, 0, 3)
            Sensor.TYPE_GYROSCOPE -> onGyro(e)
            Sensor.TYPE_LINEAR_ACCELERATION -> onLinear(e.values)
        }
    }

    private fun onGyro(e: SensorEvent) {
        if (calibrationLeft > 0) {
            for (i in 0..2) sum[i] += e.values[i]
            if (--calibrationLeft == 0) {
                for (i in 0..2) bias[i] = sum[i] / 150
                prefs.set("sapmaX", bias[0]); prefs.set("sapmaY", bias[1]); prefs.set("sapmaZ", bias[2])
                calibrated?.invoke()
            }
            return
        }
        val dt = if (lastTime == 0L) 0f else ((e.timestamp - lastTime) / 1e9f).coerceAtMost(0.05f)
        lastTime = e.timestamp
        val w = FloatArray(3) { e.values[it] - bias[it] }
        gyroSize = sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2])

        val f = forwardAxis()
        val g = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2])
        if (g < 1f) return
        val up = FloatArray(3) { gravity[it] / g }
        // sağ = ileri × yukarı
        val r = floatArrayOf(
            f[1] * up[2] - f[2] * up[1],
            f[2] * up[0] - f[0] * up[2],
            f[0] * up[1] - f[1] * up[0]
        )
        val rl = sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2])
        if (rl < 0.15f) return // tam yukarı/aşağı bakıyor
        val yaw = w[0] * up[0] + w[1] * up[1] + w[2] * up[2]
        val pitch = (w[0] * r[0] + w[1] * r[1] + w[2] * r[2]) / rl
        val roll = w[0] * f[0] + w[1] * f[1] + w[2] * f[2]

        val now = SystemClock.uptimeMillis()
        if (onTwist != null && abs(roll) > 7f && abs(yaw) < 2.5f && abs(pitch) < 2.5f && now - lastTwist > 900) {
            lastTwist = now
            freezeUntil = now + 400
            onTwist?.invoke()
        }
        if (!moving || dt == 0f || now < freezeUntil) return

        var x = -yaw
        var y = -pitch
        if (prefs.bool("tersX", false)) x = -x
        if (prefs.bool("tersY", false)) y = -y

        val speed = sqrt(x * x + y * y)
        // Titreme filtresi: yavaşken çok yumuşat, hızlıyken gecikme olmasın.
        val smooth = prefs.float("yumusatma", 0.5f)
        val alpha = (1f - smooth * 0.85f + speed * 0.5f).coerceIn(0.1f, 1f)
        smoothX += alpha * (x - smoothX)
        smoothY += alpha * (y - smoothY)
        if (speed < prefs.float("oluBolge", 0.02f)) return

        val gain = prefs.float("hiz", 900f) * (1f + prefs.float("ivme", 0.4f) * speed)
        if (scrollMode) Hid.scroll(-smoothY * dt * 12f, smoothX * dt * 12f)
        else Hid.move(smoothX * gain * dt, smoothY * gain * dt)
    }

    /** Parmak vurması: bilek dönmezken gelen çok kısa ve keskin titreşim. */
    private fun onLinear(v: FloatArray) {
        val a = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        val threshold = prefs.float("cimdikEsik", 3.5f)
        val now = SystemClock.uptimeMillis()
        if (spikeStart == 0L) {
            if (a > threshold && gyroSize < 1.2f && now - lastPinch > 160) {
                spikeStart = now
                spikeTooStrong = false
            }
            return
        }
        if (a > threshold * 5f) spikeTooStrong = true // çarpma, vurma değil
        if (a < threshold * 0.5f) {
            val short = now - spikeStart < 120
            spikeStart = 0L
            if (!short || spikeTooStrong || gyroSize > 1.5f) return
            val double = now - lastPinch < 600
            lastPinch = if (double) 0L else now
            freezeUntil = now + 180
            onPinch?.invoke(double)
        } else if (now - spikeStart > 250) spikeStart = 0L
    }
}
