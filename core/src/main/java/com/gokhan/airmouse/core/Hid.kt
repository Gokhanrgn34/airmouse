package com.gokhan.airmouse.core

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/**
 * Cihazı standart Bluetooth fare + klavye + medya kumandası olarak tanıtır.
 * Karşı tarafta (PC, telefon, tablet, TV) program gerekmez.
 */
@SuppressLint("MissingPermission")
object Hid {
    const val LEFT = 1
    const val RIGHT = 2
    const val MIDDLE = 4

    private const val ID_MOUSE = 1
    private const val ID_KEYBOARD = 2
    private const val ID_CONSUMER = 3

    private val main = Handler(Looper.getMainLooper())
    private var adapter: BluetoothAdapter? = null
    private var hid: BluetoothHidDevice? = null
    private var requesting = false
    private var registered = false
    private var prefs: Prefs? = null

    var host: BluetoothDevice? = null
        private set
    private var bluetoothStatus = "Hazırlanıyor…"
    private var relayText = ""
    private var relay: ((Int, ByteArray) -> Unit)? = null
    val status get() = if (relay != null) relayText else bluetoothStatus
    var onChange: (() -> Unit)? = null

    private var buttons = 0
    private var restX = 0f
    private var restY = 0f
    private var restWheel = 0f
    private var restPan = 0f
    private val typing = ArrayDeque<Pair<Int, Int>>()
    private var typingActive = false

    /** Bluetooth yerine başka bir yoldan gönder (saatten kendi telefonuna). */
    fun useRelay(text: String, sender: (Int, ByteArray) -> Unit) {
        host?.let { hid?.disconnect(it) }
        prefs?.set("sonCihaz", "")
        relay = sender
        relayStatus(text)
    }

    fun relayStatus(text: String) {
        relayText = text
        main.post { onChange?.invoke() }
    }

    private fun update(text: String) {
        bluetoothStatus = text
        main.post { onChange?.invoke() }
    }

    /** Her onResume'da çağrılır; uygulama arka plana gidince Android kaydı siler. */
    fun start(context: Context) {
        val app = context.applicationContext
        prefs = Prefs(app)
        val a = app.getSystemService(BluetoothManager::class.java)?.adapter
        adapter = a
        if (a == null) return update("Bu cihazda Bluetooth yok")
        if (!a.isEnabled) return update("Bluetooth kapalı")
        if (hid != null) {
            if (!registered) register(app) else onChange?.invoke()
            return
        }
        if (requesting) return
        requesting = a.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                requesting = false
                hid = proxy as BluetoothHidDevice
                register(app)
            }

            override fun onServiceDisconnected(profile: Int) {
                requesting = false
                hid = null
                registered = false
                host = null
                update("Bluetooth servisi kapandı")
            }
        }, BluetoothProfile.HID_DEVICE)
        if (!requesting) update("Bu cihaz Bluetooth fare olmayı desteklemiyor")
    }

    private fun register(context: Context) {
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Air Mouse", "Uzaktan fare ve klavye", "Gokhan Ergun",
            BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR
        )
        val ok = hid?.registerApp(sdp, null, null, context.mainExecutor, callback) ?: false
        if (!ok) update("Fare kaydı yapılamadı. Uygulamayı kapatıp açın")
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
            registered = isRegistered
            if (!isRegistered) {
                host = null
                return update("Beklemede")
            }
            val connected = hid?.getDevicesMatchingConnectionStates(intArrayOf(BluetoothProfile.STATE_CONNECTED))
            if (!connected.isNullOrEmpty()) {
                host = connected[0]
                return update("Bağlı: ${name(connected[0])}")
            }
            update("Hazır. Bir cihaz seçin")
            val last = prefs?.string("sonCihaz", "") ?: ""
            bonded().firstOrNull { it.address == last }?.let { connect(it) }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    prefs?.set("sonCihaz", device.address)
                    update("Bağlı: ${name(device)}")
                }
                BluetoothProfile.STATE_CONNECTING -> update("Bağlanıyor: ${name(device)}")
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == device) host = null
                    buttons = 0
                    update("Bağlantı kesildi")
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val size = when (id.toInt()) { ID_MOUSE -> 7; ID_KEYBOARD -> 8; else -> 2 }
            hid?.replyReport(device, type, id, ByteArray(size))
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    fun bonded(): List<BluetoothDevice> =
        try { adapter?.bondedDevices?.toList() ?: emptyList() } catch (e: SecurityException) { emptyList() }

    fun name(d: BluetoothDevice): String =
        try { d.name ?: d.address } catch (e: SecurityException) { d.address }

    fun connect(device: BluetoothDevice) {
        relay = null
        val h = hid ?: return update("Henüz hazır değil")
        host?.let { if (it != device) h.disconnect(it) }
        update("Bağlanıyor: ${name(device)}")
        if (!h.connect(device)) update("Bağlanılamadı: ${name(device)}")
    }

    fun disconnect() {
        relay = null
        main.post { onChange?.invoke() }
        prefs?.set("sonCihaz", "")
        host?.let { hid?.disconnect(it) }
    }

    private fun send(id: Int, data: ByteArray) {
        relay?.let { return it(id, data) }
        val d = host ?: return
        hid?.sendReport(d, id, data)
    }

    private fun mouse(x: Int, y: Int, wheel: Int, pan: Int) {
        send(ID_MOUSE, byteArrayOf(
            buttons.toByte(), x.toByte(), (x shr 8).toByte(), y.toByte(), (y shr 8).toByte(),
            wheel.toByte(), pan.toByte()
        ))
    }

    /** Küsuratlar biriktirilir, yavaş hareketler kaybolmaz. */
    fun move(dx: Float, dy: Float) {
        restX += dx
        restY += dy
        val x = restX.roundToInt().coerceIn(-32000, 32000)
        val y = restY.roundToInt().coerceIn(-32000, 32000)
        if (x == 0 && y == 0) return
        restX -= x
        restY -= y
        mouse(x, y, 0, 0)
    }

    fun scroll(vertical: Float, horizontal: Float = 0f) {
        restWheel += vertical
        restPan += horizontal
        val w = restWheel.toInt().coerceIn(-127, 127)
        val p = restPan.toInt().coerceIn(-127, 127)
        if (w == 0 && p == 0) return
        restWheel -= w
        restPan -= p
        mouse(0, 0, w, p)
    }

    fun press(button: Int) {
        buttons = buttons or button
        mouse(0, 0, 0, 0)
    }

    fun release(button: Int) {
        buttons = buttons and button.inv()
        mouse(0, 0, 0, 0)
    }

    fun isPressed(button: Int) = buttons and button != 0

    fun click(button: Int) {
        press(button)
        main.postDelayed({ release(button) }, 30)
    }

    fun doubleClick() {
        click(LEFT)
        main.postDelayed({ click(LEFT) }, 90)
    }

    private fun keyboard(modifiers: Int, key: Int) {
        send(ID_KEYBOARD, byteArrayOf(modifiers.toByte(), 0, key.toByte(), 0, 0, 0, 0, 0))
    }

    /** Tuşları sırayla gönderir (yazı yazarken karakter kaybolmasın). */
    fun key(key: Int, modifiers: Int = 0) {
        typing.addLast(modifiers to key)
        if (!typingActive) nextKey()
    }

    private fun nextKey() {
        val k = typing.removeFirstOrNull()
        if (k == null) { typingActive = false; return }
        typingActive = true
        keyboard(k.first, k.second)
        main.postDelayed({
            keyboard(0, 0)
            main.postDelayed({ nextKey() }, 8)
        }, 12)
    }

    fun modifier(modifiers: Int) = keyboard(modifiers, 0)

    fun media(usage: Int) {
        send(ID_CONSUMER, byteArrayOf(usage.toByte(), (usage shr 8).toByte()))
        main.postDelayed({ send(ID_CONSUMER, byteArrayOf(0, 0)) }, 40)
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    private val DESCRIPTOR = bytes(
        // Fare: 5 tuş, 16 bit X/Y, dikey ve yatay tekerlek
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, ID_MOUSE, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x81, 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x16, 0x01, 0x80, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x06,
        0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0,
        // Klavye
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, ID_KEYBOARD,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x03,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x05, 0x07, 0x19, 0x00, 0x29, 0xFF, 0x81, 0x00,
        0xC0,
        // Medya tuşları
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, ID_CONSUMER,
        0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
        0xC0
    )
}
