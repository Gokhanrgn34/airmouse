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
        node = null
        main.removeCallbacks(noAnswer)
        Wearable.getNodeClient(app).connectedNodes
            .addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) Hid.relayStatus("Saat telefona bağlı değil")
                else {
                    Hid.relayStatus("Telefon yanıtı bekleniyor…")
                    nodes.forEach { client?.sendMessage(it.id, "/ping", ByteArray(0)) }
                    main.postDelayed(noAnswer, 5000)
                }
            }
            .addOnFailureListener { Hid.relayStatus("Hata: ${it.message}") }
    }

    private val noAnswer = Runnable { Hid.relayStatus("Yanıt yok: telefonda uygulamayı aç/güncelle") }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != "/pong" && event.path != "/kapali") return
        main.removeCallbacks(noAnswer)
        node = event.sourceNodeId
        Hid.relayStatus(if (event.path == "/pong") "Bağlı: telefonum" else "Telefonda erişilebilirlik izni kapalı")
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
