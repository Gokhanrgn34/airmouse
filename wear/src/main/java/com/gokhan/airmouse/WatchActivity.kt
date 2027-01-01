package com.gokhan.airmouse

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import com.gokhan.airmouse.core.*

private const val BACK = 0xFF000000.toInt()
private const val CARD = 0xFF1B2740.toInt()
private const val ACCENT = 0xFF38BDF8.toInt()
private const val TEXT = 0xFFE5EDF7.toInt()

private class Item(val name: String, val action: (Button) -> Unit)

class WatchActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var motion: Motion
    private var status: TextView? = null
    private var page = "ana"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        // Ön kol yönü: sol kolda +X, sağ kolda -X
        motion = Motion(this) { floatArrayOf(if (prefs.bool("sagKol", false)) -1f else 1f, 0f, 0f) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        show("ana")
        requestBluetooth()
    }

    private fun hasBluetooth() = Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun requestBluetooth() {
        val wanted = mutableListOf<String>()
        if (!hasBluetooth()) {
            wanted.add(Manifest.permission.BLUETOOTH_CONNECT)
            wanted.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), 1)
    }

    private fun connectStart() {
        KeepAliveService.start(this)
        Hid.start(this)
        if (prefs.bool("telefonModu", false)) PhoneLink.connect(this)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (hasBluetooth()) connectStart()
    }

    override fun onResume() {
        super.onResume()
        Hid.onChange = { status?.text = Hid.status }
        if (hasBluetooth()) connectStart()
        status?.text = Hid.status
        if (page == "hava") show("hava")
    }

    override fun onPause() {
        super.onPause()
        motion.stop()
        Hid.release(Hid.LEFT or Hid.RIGHT or Hid.MIDDLE)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (page == "ana") super.onBackPressed() else show("ana")
    }

    /** Döner / dokunmatik çerçeve = fare tekerleği */
    override fun dispatchGenericMotionEvent(e: MotionEvent): Boolean {
        if ((page == "hava" || page == "pad") && e.action == MotionEvent.ACTION_SCROLL &&
            e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
        ) {
            Hid.scroll(e.getAxisValue(MotionEvent.AXIS_SCROLL) * prefs.float("kaydirmaHizi", 1f) * 2f)
            return true
        }
        return super.dispatchGenericMotionEvent(e)
    }

    private fun buzz(ms: Long = 30) {
        getSystemService(Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun shape(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(24).toFloat() }

    private fun button(text: String, color: Int = CARD, action: (Button) -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.textSize = 13f
        b.setTextColor(if (color == ACCENT) BACK else TEXT)
        b.background = shape(color)
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        b.setPadding(dp(4), dp(4), dp(4), dp(4))
        b.setOnClickListener {
            buzz(15)
            action(b)
        }
        return b
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(BACK)
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        views.forEach {
            addView(it, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
    }

    private fun label(text: String): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = 11f
        t.gravity = Gravity.CENTER
        t.setTextColor(ACCENT)
        t.maxLines = 2
        return t
    }

    /** Yuvarlak ekrana göre kenar boşluklu kaydırılabilir liste. */
    private fun list(title: String, items: List<Item>) {
        val c = column()
        c.setPadding(dp(20), dp(32), dp(20), dp(48))
        val head = label(title)
        c.addView(head)
        items.forEach {
            c.addView(button(it.name, action = it.action),
                LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(4) })
        }
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(BACK)
        scroll.isFocusableInTouchMode = true
        scroll.addView(c)
        setContentView(scroll)
        scroll.requestFocus()
        if (page == "ana") status = head
    }

    private fun show(name: String) {
        page = name
        motion.stop()
        motion.onPinch = null
        motion.onTwist = null
        motion.scrollMode = false
        status = null
        Hid.release(Hid.LEFT)
        when (name) {
            "ana" -> list(Hid.status, listOf(
                Item("📱 Telefonumu kontrol et") {
                    prefs.set("telefonModu", true)
                    PhoneLink.connect(this)
                },
                Item("🖱 Hava Faresi") { show("hava") },
                Item("Touchpad") { show("pad") },
                Item("Medya") { show("medya") },
                Item("Sunum") { show("sunum") },
                Item("Cihaz bağla") { show("cihaz") },
                Item("Ayarlar") { show("ayar") }
            ))
            "hava" -> airPage()
            "pad" -> padPage()
            "medya" -> list("Medya", listOf(
                Item("⏯ Oynat / Duraklat") { Hid.media(0xCD) },
                Item("⏭ Sonraki") { Hid.media(0xB5) },
                Item("⏮ Önceki") { Hid.media(0xB6) },
                Item("Ses +") { Hid.media(0xE9) },
                Item("Ses −") { Hid.media(0xEA) },
                Item("Sessiz") { Hid.media(0xE2) },
                Item("Geri") { Hid.media(0x224) },
                Item("Ana ekran") { Hid.media(0x223) },
                Item("← Menü") { show("ana") }
            ))
            "sunum" -> presentationPage()
            "cihaz" -> devicePage()
            else -> settingsPage()
        }
    }

    private fun airPage() {
        val c = column()
        c.setPadding(dp(14), dp(14), dp(14), dp(14))
        val head = label(Hid.status)
        status = head
        c.addView(head)
        c.addView(row(
            button("Sürükle") {
                if (Hid.isPressed(Hid.LEFT)) Hid.release(Hid.LEFT) else Hid.press(Hid.LEFT)
                it.text = if (Hid.isPressed(Hid.LEFT)) "Bırak" else "Sürükle"
            },
            button("Kaydır") {
                motion.scrollMode = !motion.scrollMode
                it.text = if (motion.scrollMode) "İmleç" else "Kaydır"
            }
        ), LinearLayout.LayoutParams(-1, 0, 1f))
        c.addView(button("SOL TIK", ACCENT) { Hid.click(Hid.LEFT) }, LinearLayout.LayoutParams(-1, 0, 1.4f))
        c.addView(row(
            button("Dur") {
                motion.moving = !motion.moving
                it.text = if (motion.moving) "Dur" else "Devam"
            },
            button("Sağ tık") { Hid.click(Hid.RIGHT) }
        ), LinearLayout.LayoutParams(-1, 0, 1f))
        c.addView(button("← Menü") { show("ana") }, LinearLayout.LayoutParams(dp(90), dp(30)))
        c.isFocusableInTouchMode = true
        setContentView(c)
        c.requestFocus()
        startAir()
        if (!motion.available) head.text = "Jiroskop yok"
    }

    private fun startAir() {
        val pinch = prefs.bool("cimdik", true)
        if (pinch) {
            motion.onPinch = { double ->
                buzz()
                if (double && prefs.bool("cimdikCiftSag", false)) Hid.click(Hid.RIGHT) else Hid.click(Hid.LEFT)
            }
        }
        if (prefs.bool("bilekSag", false)) {
            motion.onTwist = {
                buzz(80)
                Hid.click(Hid.RIGHT)
            }
        }
        motion.start(pinch)
        motion.moving = true
    }

    private fun padPage() {
        val frame = FrameLayout(this)
        frame.addView(TouchPad(this, "parmağını gezdir", BACK, TEXT))
        frame.addView(button("←") { show("ana") },
            FrameLayout.LayoutParams(dp(56), dp(30), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        frame.addView(button("Sağ") { Hid.click(Hid.RIGHT) },
            FrameLayout.LayoutParams(dp(70), dp(36), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        frame.isFocusableInTouchMode = true
        setContentView(frame)
        frame.requestFocus()
    }

    private fun presentationPage() {
        val c = column()
        c.setPadding(dp(14), dp(18), dp(14), dp(14))
        val clock = Chronometer(this)
        clock.setTextColor(ACCENT)
        clock.textSize = 16f
        clock.gravity = Gravity.CENTER
        clock.base = SystemClock.elapsedRealtime()
        clock.start()
        c.addView(clock)
        c.addView(button("SONRAKİ ▶", ACCENT) { Hid.key(Keys.PAGE_DOWN) }, LinearLayout.LayoutParams(-1, 0, 2f))
        c.addView(row(
            button("◀ Önceki") { Hid.key(Keys.PAGE_UP) },
            button("Başlat") {
                Hid.key(Keys.F5)
                clock.base = SystemClock.elapsedRealtime()
            },
            button("Siyah") { Hid.key(Keys.letter('b')) }
        ), LinearLayout.LayoutParams(-1, 0, 1f))
        c.addView(button("← Menü") { show("ana") }, LinearLayout.LayoutParams(dp(90), dp(30)))
        setContentView(c)
    }

    private fun devicePage() {
        if (!hasBluetooth()) {
            requestBluetooth()
            return show("ana")
        }
        Hid.start(this)
        val items = Hid.bonded().map { d ->
            Item(Hid.name(d) + if (d == Hid.host) " ✓" else "") {
                prefs.set("telefonModu", false)
                Hid.connect(d)
                show("ana")
            }
        }.toMutableList()
        items.add(0, Item("📱 Kendi telefonum") {
            prefs.set("telefonModu", true)
            PhoneLink.connect(this)
            show("ana")
        })
        items.add(Item("➕ Yeni eşleştir") {
            startActivity(
                Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
            )
        })
        items.add(Item("Bağlantıyı kes") {
            prefs.set("telefonModu", false)
            Hid.disconnect()
            show("ana")
        })
        items.add(Item("← Menü") { show("ana") })
        list("Cihaz seç", items)
    }

    private fun toggle(name: String, key: String, def: Boolean): Item {
        fun title() = name + ": " + if (prefs.bool(key, def)) "Açık" else "Kapalı"
        return Item(title()) {
            prefs.set(key, !prefs.bool(key, def))
            it.text = title()
        }
    }

    private fun cycle(name: String, key: String, def: Float, values: List<Pair<String, Float>>): Item {
        fun title() = name + ": " + (values.firstOrNull { it.second == prefs.float(key, def) }?.first ?: "Özel")
        return Item(title()) {
            val i = values.indexOfFirst { v -> v.second == prefs.float(key, def) }
            prefs.set(key, values[(i + 1) % values.size].second)
            it.text = title()
        }
    }

    private fun settingsPage() {
        list("Ayarlar", listOf(
            cycle("Hız", "hiz", 900f, listOf("Yavaş" to 500f, "Orta" to 900f, "Hızlı" to 1500f, "Çok hızlı" to 2200f)),
            toggle("Parmak vurma ile tık", "cimdik", true),
            cycle("Vurma hassasiyeti", "cimdikEsik", 3.5f,
                listOf("Çok yüksek" to 2f, "Yüksek" to 2.7f, "Orta" to 3.5f, "Düşük" to 5f)),
            toggle("Çift vurma = sağ tık", "cimdikCiftSag", false),
            toggle("Bilek çevir = sağ tık", "bilekSag", false),
            toggle("Sağ kola takılı", "sagKol", false),
            toggle("Yatay ters", "tersX", false),
            toggle("Dikey ters", "tersY", false),
            Item("Kalibre et (masaya koy)") {
                it.text = "Kıpırdatma…"
                motion.calibrate {
                    motion.stop()
                    it.text = "Kalibrasyon tamam"
                    buzz(100)
                }
            },
            Item("← Menü") { show("ana") }
        ))
    }
}
