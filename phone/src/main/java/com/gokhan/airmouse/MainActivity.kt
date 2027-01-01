package com.gokhan.airmouse

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.*
import android.widget.*
import com.gokhan.airmouse.core.*

private class Palette(val name: String, val back: Int, val card: Int, val accent: Int, val text: Int)

private val PALETTES = listOf(
    Palette("Gece Mavisi", 0xFF0B1220.toInt(), 0xFF1B2740.toInt(), 0xFF38BDF8.toInt(), 0xFFE5EDF7.toInt()),
    Palette("AMOLED Siyah", 0xFF000000.toInt(), 0xFF151515.toInt(), 0xFF22C55E.toInt(), 0xFFEDEDED.toInt()),
    Palette("Neon Mor", 0xFF140B26.toInt(), 0xFF2A1748.toInt(), 0xFFE879F9.toInt(), 0xFFF5E9FF.toInt()),
    Palette("Ateş", 0xFF170B08.toInt(), 0xFF2E1710.toInt(), 0xFFFB923C.toInt(), 0xFFFFEDE3.toInt()),
    Palette("Gün Işığı", 0xFFF1F5F9.toInt(), 0xFFFFFFFF.toInt(), 0xFF2563EB.toInt(), 0xFF0F172A.toInt())
)

private const val APK_URL = "https://github.com/Gokhanrgn34/airmouse/releases/latest"

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var motion: Motion
    private lateinit var colors: Palette
    private lateinit var status: TextView
    private lateinit var body: FrameLayout
    private val tabs = mutableListOf<Button>()
    private var tab = 0
    private var presentationStart = 0L
    private var handCamera: HandCamera? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        motion = Motion(this) { floatArrayOf(0f, 1f, 0f) }
        colors = PALETTES[prefs.int("tema", 0).coerceIn(0, PALETTES.lastIndex)]
        tab = savedInstanceState?.getInt("sekme") ?: 0
        window.statusBarColor = colors.back
        window.navigationBarColor = colors.back
        if (colors === PALETTES.last()) window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val root = column().apply { setBackgroundColor(colors.back); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val top = row()
        status = label("", 14f)
        top.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button("Cihazlar") { showDevices() })
        root.addView(top)
        body = FrameLayout(this)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = row()
        listOf("Touchpad", "Hava", "Kamera", "Klavye", "Kumanda", "Ayar").forEachIndexed { i, name ->
            val b = button(name) { show(i) }
            b.textSize = 10f
            tabs.add(b)
            bar.addView(b, weighted())
        }
        root.addView(bar)
        setContentView(root)
        show(tab)
        requestBluetooth()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("sekme", tab)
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

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (code == 2) {
            if (tab == 2) show(2)
        } else if (hasBluetooth()) {
            KeepAliveService.start(this)
            Hid.start(this)
        } else status.text = "Bluetooth izni gerekli"
    }

    override fun onResume() {
        super.onResume()
        Hid.onChange = { status.text = Hid.status }
        if (hasBluetooth()) {
            KeepAliveService.start(this)
            Hid.start(this)
        }
        status.text = Hid.status
        keepScreen()
        if (tab == 1 || tab == 2) show(tab)
    }

    override fun onPause() {
        super.onPause()
        motion.stop()
        handCamera?.stop()
        Hid.release(Hid.LEFT or Hid.RIGHT or Hid.MIDDLE)
    }

    private fun keepScreen() {
        if (prefs.bool("ekranAcik", true)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Ses tuşları: fare tıklaması, slayt veya ses. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if (!up && event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        when (prefs.int("sesTuslari", 0)) {
            0 -> {
                val b = if (up) Hid.LEFT else Hid.RIGHT
                if (!down) Hid.release(b) else if (event.repeatCount == 0) Hid.press(b)
            }
            1 -> if (down && event.repeatCount == 0) Hid.key(if (up) Keys.PAGE_UP else Keys.PAGE_DOWN)
            2 -> if (down) Hid.media(if (up) 0xE9 else 0xEA)
            else -> return super.dispatchKeyEvent(event)
        }
        return true
    }

    // ---- arayüz yardımcıları ----
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun weighted() = LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    private fun shape(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(14).toFloat() }

    private fun label(text: String, size: Float = 15f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(colors.text)
        setPadding(dp(8), dp(8), dp(8), dp(4))
    }

    private fun button(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextColor(colors.text)
        background = shape(colors.card)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(8), dp(10), dp(8), dp(10))
        setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            action()
        }
    }

    /** Basılı tutulduğu sürece etkin kalır (sürüklemek için). */
    @SuppressLint("ClickableViewAccessibility")
    private fun holdButton(text: String, down: () -> Unit, up: () -> Unit) = button(text) {}.apply {
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.alpha = 0.6f
                    v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    down()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.alpha = 1f
                    up()
                }
            }
            true
        }
    }

    private fun mouseButtons() = row().apply {
        listOf("Sol" to Hid.LEFT, "Orta" to Hid.MIDDLE, "Sağ" to Hid.RIGHT).forEach { (n, b) ->
            addView(holdButton(n, { Hid.press(b) }, { Hid.release(b) }), weighted())
        }
    }

    private fun grid(parent: LinearLayout, vararg items: Pair<String, () -> Unit>) {
        items.toList().chunked(3).forEach { line ->
            val r = row()
            line.forEach { r.addView(button(it.first, it.second), weighted()) }
            repeat(3 - line.size) { r.addView(View(this), weighted()) }
            parent.addView(r, LinearLayout.LayoutParams(-1, dp(58)))
        }
    }

    private fun scroll(content: View) = ScrollView(this).apply { addView(content) }

    private fun show(index: Int) {
        tab = index
        motion.stop()
        motion.scrollMode = false
        handCamera?.stop()
        handCamera = null
        tabs.forEachIndexed { i, b ->
            b.background = shape(if (i == index) colors.accent else colors.card)
            b.setTextColor(if (i == index) colors.back else colors.text)
        }
        body.removeAllViews()
        body.addView(
            when (index) {
                0 -> touchPage()
                1 -> airPage()
                2 -> cameraPage()
                3 -> keyboardPage()
                4 -> remotePage()
                else -> settingsPage()
            }
        )
    }

    private fun touchPage(): View = column().apply {
        val pad = TouchPad(context, "1 parmak hareket · 2 kaydır · 3 pencere", colors.card, colors.text)
        addView(pad, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(3), dp(6), dp(3), dp(6)) })
        addView(mouseButtons(), LinearLayout.LayoutParams(-1, dp(76)))
    }

    private fun airPage(): View {
        val page = column()
        if (!motion.available) {
            page.addView(label("Bu telefonda jiroskop yok; hava faresi çalışmaz. Touchpad sekmesini kullanın."))
            return page
        }
        motion.start(false)
        var locked = false
        val lock = button("Sürekli hareket: Kapalı") {}
        lock.setOnClickListener {
            locked = !locked
            motion.moving = locked
            lock.text = "Sürekli hareket: " + if (locked) "AÇIK" else "Kapalı"
        }
        page.addView(lock, LinearLayout.LayoutParams(-1, dp(52)))
        page.addView(mouseButtons(), LinearLayout.LayoutParams(-1, 0, 2f))
        val mid = row()
        val move = holdButton("BASILI TUT\nve telefonu oynat", { motion.moving = true }, { motion.moving = locked })
        move.textSize = 20f
        move.background = shape(colors.accent)
        move.setTextColor(colors.back)
        mid.addView(move, LinearLayout.LayoutParams(0, -1, 3f).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        mid.addView(TouchPad(this, "kaydır", colors.card, colors.text), weighted())
        page.addView(mid, LinearLayout.LayoutParams(-1, 0, 4f))
        val bottom = row()
        bottom.addView(holdButton("Hareketle kaydır", { motion.scrollMode = true; motion.moving = true },
            { motion.scrollMode = false; motion.moving = locked }), weighted())
        bottom.addView(button("Çift tık") { Hid.doubleClick() }, weighted())
        bottom.addView(button("Geri") { Hid.media(0x224) }, weighted())
        bottom.addView(button("Ana ekran") { Hid.media(0x223) }, weighted())
        page.addView(bottom, LinearLayout.LayoutParams(-1, dp(64)))
        return page
    }

    private fun cameraPage(): View {
        val page = column()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            page.addView(label("El hareketleriyle kontrol için ön kamera izni gerekli. Görüntü kaydedilmez, telefonun içinde işlenir."))
            page.addView(button("Kamera izni ver") { requestPermissions(arrayOf(Manifest.permission.CAMERA), 2) })
            return page
        }
        val background = button(
            if (CameraService.running) "⏹ Arka plan el kontrolünü durdur" else "▶ BU TELEFONU elle kontrol et (arka planda)"
        ) {
            if (CameraService.running) {
                CameraService.stop(this)
                body.postDelayed({ if (tab == 2) show(2) }, 300)
            } else if (AirMouseService.instance == null) {
                Toast.makeText(this, "Önce Air Mouse erişilebilirlik iznini açın", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } else {
                handCamera?.stop()
                CameraService.start(this)
                moveTaskToBack(true)
            }
        }
        page.addView(background, LinearLayout.LayoutParams(-1, dp(56)))
        if (CameraService.running) {
            page.addView(label("El kontrolü arka planda çalışıyor. Telefonu dik tut, elini ön kameraya göster.\n" +
                "🤙 yalnız serçe parmak: geri · açık eli savur: kaydır / son uygulamalar / ana ekran"))
            return page
        }
        if (AirMouseService.instance == null) {
            page.addView(button("Ekranda imleç için izni aç") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
        }
        val info = label("Kamera açılıyor…", 18f)
        info.gravity = Gravity.CENTER
        page.addView(info)
        val camera = HandCamera(this, Hid.host == null && AirMouseService.instance != null) { info.text = it }
        handCamera = camera
        val holder = FrameLayout(this)
        holder.addView(camera, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        page.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(label(
            "☝ işaret parmağı: imleç · 👌 baş+işaret: tık, tut: sürükle · baş+orta: sağ tık · baş+yüzük: çift tık\n" +
                "✌ iki parmak: kaydır · 🤟 baş+işaret+serçe, aç/kapa: yakınlaştır · ✊ yumruk: dur · 👍 oynat/duraklat", 12f
        ))
        return page
    }

    private fun turkish() = prefs.bool("turkceQ", true)

    private fun keyboardPage(): View {
        val page = column()
        val layout = if (turkish()) "Türkçe Q" else "İngilizce (US)"
        page.addView(label("Buraya yazdıkların karşı cihaza anında yazılır. Karşı klavye: $layout", 13f))
        val input = EditText(this)
        input.hint = "Yaz…"
        input.setTextColor(colors.text)
        input.setHintTextColor(colors.accent)
        input.background = shape(colors.card)
        input.setPadding(dp(12), dp(12), dp(12), dp(12))
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.minLines = 3
        input.addTextChangedListener(object : TextWatcher {
            private var before = ""
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
                before = s.toString()
            }
            override fun onTextChanged(s: CharSequence, start: Int, b: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                val now = s.toString()
                val same = before.commonPrefixWith(now).length
                repeat(before.length - same) { Hid.key(Keys.BACKSPACE) }
                Keys.type(now.substring(same), turkish())
            }
        })
        page.addView(input)
        grid(page,
            "Enter" to { Hid.key(Keys.ENTER) }, "⌫ Sil" to { Hid.key(Keys.BACKSPACE) }, "Tab" to { Hid.key(Keys.TAB) },
            "Esc" to { Hid.key(Keys.ESC) }, "▲" to { Hid.key(Keys.UP) }, "Delete" to { Hid.key(Keys.DELETE) },
            "◀" to { Hid.key(Keys.LEFT) }, "▼" to { Hid.key(Keys.DOWN) }, "▶" to { Hid.key(Keys.RIGHT) },
            "Kopyala" to { Hid.key(Keys.letter('c'), Keys.CTRL) },
            "Yapıştır" to { Hid.key(Keys.letter('v'), Keys.CTRL) },
            "Geri al" to { Hid.key(Keys.letter('z'), Keys.CTRL) },
            "Tümünü seç" to { Hid.key(Keys.letter('a'), Keys.CTRL) },
            "Kaydet" to { Hid.key(Keys.letter('s'), Keys.CTRL) },
            "Başlat" to {
                Hid.modifier(Keys.WIN)
                body.postDelayed({ Hid.modifier(0) }, 40)
                Unit
            }
        )
        return scroll(page)
    }

    private fun remotePage(): View {
        val page = column()
        page.addView(label("Medya"))
        grid(page,
            "⏮" to { Hid.media(0xB6) }, "⏯" to { Hid.media(0xCD) }, "⏭" to { Hid.media(0xB5) },
            "Ses −" to { Hid.media(0xEA) }, "Sessiz" to { Hid.media(0xE2) }, "Ses +" to { Hid.media(0xE9) },
            "Parlaklık −" to { Hid.media(0x70) }, "Tam ekran" to { Hid.key(Keys.letter('f')) },
            "Parlaklık +" to { Hid.media(0x6F) }
        )
        page.addView(label("Sunum"))
        val time = label("Süre: 00:00", 18f)
        val tick = object : Runnable {
            override fun run() {
                if (!time.isAttachedToWindow || presentationStart == 0L) return
                val s = (SystemClock.elapsedRealtime() - presentationStart) / 1000
                time.text = "Süre: %02d:%02d".format(s / 60, s % 60)
                time.postDelayed(this, 1000)
            }
        }
        page.addView(time)
        time.post(tick)
        grid(page,
            "Başlat (F5)" to {
                Hid.key(Keys.F5)
                presentationStart = SystemClock.elapsedRealtime()
                time.removeCallbacks(tick)
                time.post(tick)
                Unit
            },
            "Siyah ekran" to { Hid.key(Keys.letter('b')) },
            "Bitir" to {
                Hid.key(Keys.ESC)
                presentationStart = 0L
            },
            "◀ Önceki" to { Hid.key(Keys.PAGE_UP) },
            "Sonraki ▶" to { Hid.key(Keys.PAGE_DOWN) }
        )
        page.addView(label("Bilgisayar"))
        grid(page,
            "Alt+Tab" to { Hid.key(Keys.TAB, Keys.ALT) },
            "Masaüstü" to { Hid.key(Keys.letter('d'), Keys.WIN) },
            "Kapat (Alt+F4)" to { Hid.key(Keys.F4, Keys.ALT) },
            "Yeni sekme" to { Hid.key(Keys.letter('t'), Keys.CTRL) },
            "Sekme kapat" to { Hid.key(Keys.letter('w'), Keys.CTRL) },
            "Kilitle" to { Hid.key(Keys.letter('l'), Keys.WIN) }
        )
        page.addView(label("Telefon / tablet / TV"))
        grid(page,
            "Geri" to { Hid.media(0x224) }, "Ana ekran" to { Hid.media(0x223) }, "Güç" to { Hid.media(0x30) }
        )
        return scroll(page)
    }

    private fun settingsPage(): View {
        val page = column()
        slider(page, "Hava faresi hızı", "hiz", 900f, 200f, 2500f)
        slider(page, "Touchpad hızı", "padHiz", 1.6f, 0.5f, 5f)
        slider(page, "İvme (hızlı harekette daha uzağa)", "ivme", 0.4f, 0f, 1.5f)
        slider(page, "Titreme filtresi", "yumusatma", 0.5f, 0f, 1f)
        slider(page, "Ölü bölge", "oluBolge", 0.02f, 0f, 0.12f)
        slider(page, "Kaydırma hızı", "kaydirmaHizi", 1f, 0.3f, 3f)
        slider(page, "Kamera el takibi hızı", "kameraHiz", 1f, 0.3f, 3f)
        toggle(page, "Kamera: yatayı ters çevir", "kameraTers", false)
        toggle(page, "Kamera: açık el savurma (sayfa / pencere)", "elSavurma", false)
        toggle(page, "Dokunarak tıklama", "dokunTikla", true)
        toggle(page, "Sağ kenardan kaydırma", "kenarKaydirma", true)
        toggle(page, "İki parmakla yakınlaştırma", "yakinlastirma", true)
        toggle(page, "Doğal (ters) kaydırma", "dogalKaydirma", false)
        toggle(page, "Hava faresi yatayı ters çevir", "tersX", false)
        toggle(page, "Hava faresi dikeyi ters çevir", "tersY", false)
        toggle(page, "Karşı cihazın klavyesi Türkçe Q", "turkceQ", true)
        toggle(page, "Ekran hep açık", "ekranAcik", true)
        val volume = listOf("sol / sağ tık", "slayt değiştir", "karşı cihazın sesi", "telefonun sesi")
        val keys = button("Ses tuşları: " + volume[prefs.int("sesTuslari", 0)]) {}
        keys.setOnClickListener {
            val n = (prefs.int("sesTuslari", 0) + 1) % volume.size
            prefs.set("sesTuslari", n)
            keys.text = "Ses tuşları: " + volume[n]
        }
        page.addView(keys)
        page.addView(button("Tema: ${colors.name}") {
            prefs.set("tema", (PALETTES.indexOf(colors) + 1) % PALETTES.size)
            recreate()
        })
        page.addView(button("Jiroskopu kalibre et (telefonu masaya koy)") {
            Toast.makeText(this, "Kıpırdatma…", Toast.LENGTH_SHORT).show()
            motion.calibrate {
                motion.stop()
                Toast.makeText(this, "Kalibrasyon tamam", Toast.LENGTH_SHORT).show()
            }
        })
        val watchTime = getSharedPreferences("ayarlar", MODE_PRIVATE).getLong("saatSonMesaj", 0L)
        page.addView(label(
            "Telefon kontrol izni: " + (if (AirMouseService.instance != null) "AÇIK" else "KAPALI") +
                "\nSaatten son mesaj: " + (if (watchTime == 0L) "hiç gelmedi"
            else "${(System.currentTimeMillis() - watchTime) / 1000} sn önce")
        ))
        page.addView(button("İmleci sına (ekranda nokta görünmeli)") {
            val service = AirMouseService.instance
            if (service == null) Toast.makeText(this, "İzin kapalı", Toast.LENGTH_SHORT).show()
            else service.showCursor()
        })
        page.addView(button("Saatten bu telefonu kontrol: izni aç") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        page.addView(button("Yeni sürümü indir") { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APK_URL))) })
        val version = packageManager.getPackageInfo(packageName, 0).versionName
        page.addView(label("Sürüm $version · Gökhan Ergün tarafından yapılmıştır", 12f))
        return scroll(page)
    }

    private fun slider(parent: LinearLayout, name: String, key: String, def: Float, low: Float, high: Float) {
        parent.addView(label(name))
        val bar = SeekBar(this)
        bar.max = 100
        bar.progress = ((prefs.float(key, def) - low) / (high - low) * 100).toInt()
        bar.progressTintList = ColorStateList.valueOf(colors.accent)
        bar.thumbTintList = ColorStateList.valueOf(colors.accent)
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                if (user) prefs.set(key, low + (high - low) * p / 100f)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        parent.addView(bar)
    }

    private fun toggle(parent: LinearLayout, name: String, key: String, def: Boolean) {
        val s = Switch(this)
        s.text = name
        s.setTextColor(colors.text)
        s.isChecked = prefs.bool(key, def)
        s.setPadding(dp(8), dp(10), dp(8), dp(10))
        s.setOnCheckedChangeListener { _, on ->
            prefs.set(key, on)
            if (key == "ekranAcik") keepScreen()
        }
        parent.addView(s)
    }

    private fun showDevices() {
        if (!hasBluetooth()) return requestBluetooth()
        Hid.start(this)
        val devices = Hid.bonded()
        val items = devices.map { Hid.name(it) + if (it == Hid.host) "  ✓" else "" } +
            "➕ Yeni cihaz eşleştir (görünür yap)" + "Bağlantıyı kes"
        AlertDialog.Builder(this).setTitle("Bağlanılacak cihaz")
            .setItems(items.toTypedArray()) { _, i ->
                when {
                    i < devices.size -> Hid.connect(devices[i])
                    i == devices.size -> startActivity(
                        Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)
                    )
                    else -> Hid.disconnect()
                }
            }.show()
    }
}
