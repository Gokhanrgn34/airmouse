package com.gokhan.airmouse

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.gokhan.airmouse.core.Hid
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable

/** Saatin kendi eşli telefonunu kontrol etmesi: komutlar Wear bağlantısından gider. */
object PhoneLink : MessageClient.OnMessageReceivedListener {
    private val main = Handler(Looper.getMainLooper())
    private var client: MessageClient? = null
    private var node: String? = null

    private var buttons = 0
    private var x = 0
    private var y = 0
    private var wheel = 0
    private var pan = 0
    private var waiting = false
    private val flushLater = Runnable { flush() }

    fun connect(context: Context) {
        val app = context.applicationContext
        Hid.useRelay("Telefon aranıyor…", ::relay)
        client = Wearable.getMessageClient(app).also {
            it.removeListener(this)
            it.addListener(this)
        }
        Wearable.getNodeClient(app).connectedNodes
            .addOnSuccessListener { nodes ->
                node = (nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull())?.id
                if (node == null) Hid.relayStatus("Telefon bulunamadı")
                else {
                    Hid.relayStatus("Telefonda izni açın")
                    send("/ping", ByteArray(0))
                }
            }
            .addOnFailureListener { Hid.relayStatus("Telefona ulaşılamadı") }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == "/pong") Hid.relayStatus("Bağlı: telefonum")
    }

    private fun send(path: String, data: ByteArray) {
        val target = node ?: return
        client?.sendMessage(target, path, data)
    }

    /** Hareketler 30 ms'de bir toplu gönderilir; tuş değişimi beklemeden gider. */
    private fun relay(id: Int, data: ByteArray) {
        if (id != 1) {
            flush()
            send("/hid", byteArrayOf(id.toByte()) + data)
            return
        }
        val pressed = data[0].toInt()
        val changed = pressed != buttons
        if (changed) flush()
        buttons = pressed
        x += ((data[2].toInt() shl 8) or (data[1].toInt() and 0xFF)).toShort().toInt()
        y += ((data[4].toInt() shl 8) or (data[3].toInt() and 0xFF)).toShort().toInt()
        wheel += data[5].toInt()
        pan += data[6].toInt()
        if (changed) {
            waiting = true
            flush()
        } else if (!waiting) {
            waiting = true
            main.postDelayed(flushLater, 30)
        }
    }

    private fun flush() {
        if (!waiting) return
        waiting = false
        main.removeCallbacks(flushLater)
        val w = wheel.coerceIn(-127, 127)
        val p = pan.coerceIn(-127, 127)
        send(
            "/hid", byteArrayOf(
                1, buttons.toByte(), x.toByte(), (x shr 8).toByte(), y.toByte(), (y shr 8).toByte(),
                w.toByte(), p.toByte()
            )
        )
        x = 0
        y = 0
        wheel = 0
        pan = 0
    }
}
