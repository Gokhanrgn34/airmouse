package com.gokhan.airmouse

import android.os.Handler
import android.os.Looper
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/** Saatten gelen mesajlar; uygulama kapalı olsa bile sistem bu servisi uyandırır. */
class WearListener : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        val path = event.path
        val data = event.data
        val from = event.sourceNodeId
        val app = applicationContext
        Handler(Looper.getMainLooper()).post {
            val service = AirMouseService.instance
            app.getSharedPreferences("ayarlar", MODE_PRIVATE).edit()
                .putLong("saatSonMesaj", System.currentTimeMillis()).apply()
            if (path == "/ping") {
                val answer = if (service != null) "/pong" else "/kapali"
                Wearable.getMessageClient(app).sendMessage(from, answer, ByteArray(0))
                service?.showCursor()
            } else if (path == "/hid") service?.handle(data)
        }
    }
}
