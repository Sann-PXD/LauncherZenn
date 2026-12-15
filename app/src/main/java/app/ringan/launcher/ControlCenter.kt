package app.ringan.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.telephony.TelephonyManager
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Ubin kaca. Ikon digambar di tengah dengan ukuran tetap (52% ubin) supaya tidak terpotong
class CcTile(ctx: Context, kind: Int, px: Int, private val rad: Float, private val d: Float) : FrameLayout(ctx) {
    val glyph = GlyphView(ctx, kind)
    var active = false
        set(v) {
            field = v
            pasang()
        }

    init {
        val gs = (px * 0.52f).toInt()
        addView(glyph, LayoutParams(gs, gs, Gravity.CENTER))
        pasang()
        isClickable = true
        setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(2.5f)).start()
            }
            false
        }
    }

    private fun pasang() {
        background = if (active) Ui.rounded(Color.argb(245, 255, 255, 255), rad) else GlassDrawable(rad, GlassDrawable.CC, d * 1.3f)
        glyph.tint = if (active) Color.argb(255, 40, 40, 44) else Color.WHITE
    }
}

// Slider kaca: baru berubah setelah digeser (supaya tahan-untuk-pindah tidak mengubah nilai)
class SliderView(ctx: Context, private val vertical: Boolean, private val rad: Float) : FrameLayout(ctx) {
    var value = 0.5f
        set(v) {
            field = v.coerceIn(0f, 1f)
            invalidate()
        }
    var onChange: ((Float) -> Unit)? = null
    var onStart: (() -> Boolean)? = null
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val r = RectF()
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var x0 = 0f
    private var y0 = 0f
    private var active = false

    init {
        setWillNotDraw(false)
        fill.color = Ui.w(150)
    }

    override fun dispatchDraw(c: Canvas) {
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        clip.reset()
        clip.addRoundRect(r, rad, rad, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        if (vertical) {
            c.drawRect(0f, height * (1f - value), width.toFloat(), height.toFloat(), fill)
        } else {
            c.drawRect(0f, 0f, width * value, height.toFloat(), fill)
        }
        c.restore()
        super.dispatchDraw(c)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x
                y0 = e.y
                active = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!active && hypot(e.x - x0, e.y - y0) > slop) {
                    active = onStart?.invoke() != false
                    if (active) parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (active) ubah(e)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> active = false
        }
        return true
    }

    private fun ubah(e: MotionEvent) {
        value = if (vertical) 1f - e.y / height else e.x / width
        onChange?.invoke(value)
    }
}

// Pusat Kontrol ala iPhone. Isi halaman utama bisa diatur posisinya (tahan lalu geser)
class ControlCenter(
    private val act: Activity,
    private val topPad: Int,
    private val botPad: Int,
    private val onClose: () -> Unit
) : FrameLayout(act) {

    // Satu modul di grid 4 kolom: ukuran sc x sr, posisi bawaan dc,dr, posisi sekarang c,r
    class Mod(val id: String, val box: WidgetBox, val sc: Int, val sr: Int, val dc: Int, val dr: Int) {
        var c = dc
        var r = dr
    }

    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private val WC = ViewGroup.LayoutParams.WRAP_CONTENT
    private val d = act.resources.displayMetrics.density
    private val sw = act.resources.displayMetrics.widthPixels
    private val sh = act.resources.displayMetrics.heightPixels
    private val mg = (32 * d).toInt()
    private val gap = (14 * d).toInt()
    private val u = (sw - 2 * mg - 3 * gap) / 4
    private val top0 = topPad + (56 * d).toInt()
    private val rows8 = max(6, min(8, (sh - top0 - botPad - (24 * d).toInt()) / (u + gap)))
    private val ease = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val hd = Handler(Looper.getMainLooper())
    private val cr = act.contentResolver
    private val am = act.getSystemService(AudioManager::class.java)
    private val nm = act.getSystemService(NotificationManager::class.java)
    private val cm = act.getSystemService(CameraManager::class.java)
    private val sp = act.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    private val trad = if (sp.getBoolean("ccsquare", false)) 22f * d else 999f
    private val pages = Array(3) { FrameLayout(act) }
    private val side = ArrayList<GlyphView>()
    private val upd = ArrayList<() -> Unit>()
    private val mods = ArrayList<Mod>()
    private var cur = 0
    private var torchId: String? = null
    private var torchOn = false
    private var pct = 50
    private var ctrl: MediaController? = null
    private var dsx = 0f
    private var dsy = 0f

    private val miniArt = ImageView(act)
    private val miniTitle = TextView(act)
    private var miniPlay: GlyphView? = null
    private val bigArt = ImageView(act)
    private val bigTitle = TextView(act)
    private val bigArtist = TextView(act)
    private val prog = SliderView(act, false, 3 * d)
    private var bigPlay: GlyphView? = null
    private val carrier = TextView(act)
    private val batTxt = TextView(act)
    private val batIcon = GlyphView(act, G.BATT)

    private val torchCb = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchId) {
                torchOn = enabled
                refreshStates()
            }
        }
    }
    private val bc = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = baca(i)
    }
    private val poll = object : Runnable {
        override fun run() {
            media()
            hd.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Float) = (v * d).toInt()

    private fun toast(s: String) = Toast.makeText(act, s, Toast.LENGTH_SHORT).show()

    private fun tv(t: String, sp2: Float, c: Int, bold: Boolean): TextView {
        val x = TextView(act)
        x.text = t
        x.textSize = sp2
        x.setTextColor(c)
        if (bold) x.typeface = Typeface.DEFAULT_BOLD
        return x
    }

    init {
        setBackgroundColor(Color.argb(105, 0, 0, 0))
        isClickable = true
        val det = GestureDetector(act, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                onClose()
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                AlertDialog.Builder(act)
                    .setTitle("Reset susunan Pusat Kontrol?")
                    .setPositiveButton("Reset") { _, _ -> resetPos() }
                    .setNegativeButton("Batal", null)
                    .show()
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (vy < -900f) {
                    onClose()
                    return true
                }
                return false
            }
        })
        setOnTouchListener { _, e ->
            det.onTouchEvent(e)
            true
        }
        torchId = try {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        } catch (e: Exception) {
            null
        }
        for (i in 0 until 3) {
            addView(pages[i], LayoutParams(MP, MP))
            if (i > 0) {
                pages[i].visibility = View.INVISIBLE
                pages[i].alpha = 0f
            }
        }
        buildMain(pages[0])
        buildMedia(pages[1])
        buildConn(pages[2])
        buildStatus()
        buildSide()
        refreshStates()
    }

    // ---------- util ----------

    private fun add(v: View, x: Int, y: Int, w: Int, h: Int) {
        val lp = LayoutParams(w, h)
        lp.leftMargin = x
        lp.topMargin = y
        addView(v, lp)
    }

    private fun placeIn(p: FrameLayout, v: View, x: Int, y: Int, w: Int, h: Int) {
        val lp = LayoutParams(w, h)
        lp.leftMargin = x
        lp.topMargin = y
        p.addView(v, lp)
    }

    private fun put(p: FrameLayout, v: View, c: Float, r: Float, sc: Float, sr: Float) {
        placeIn(
            p, v, (mg + c * (u + gap)).toInt(), (top0 + r * (u + gap)).toInt(),
            (sc * u + (sc - 1) * gap).toInt(), (sr * u + (sr - 1) * gap).toInt()
        )
    }

    private fun roundOutline(v: View, r: Float) {
        v.clipToOutline = true
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) {
                o.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
    }

    private fun buka(i: Intent, fb: Intent? = null, tutup: Boolean = true) {
        if (tutup) onClose()
        hd.postDelayed({
            try {
                act.startActivity(i)
            } catch (e: Exception) {
                try {
                    if (fb != null) act.startActivity(fb) else toast("Tidak tersedia di HP ini")
                } catch (e2: Exception) {
                    toast("Tidak tersedia di HP ini")
                }
            }
        }, if (tutup) 220L else 0L)
    }

    private fun panel(act29: String, fb: String) {
        if (Build.VERSION.SDK_INT >= 29) buka(Intent(act29), Intent(fb), false) else buka(Intent(fb))
    }

    private fun izinTulis(): Boolean {
        if (Settings.System.canWrite(act)) return true
        toast("Izinkan LauncherZenn mengubah pengaturan sistem")
        buka(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + act.packageName)))
        return false
    }

    private fun tile(kind: Int, px: Int, tap: () -> Unit): CcTile {
        val t = CcTile(act, kind, px, trad, d)
        t.setOnClickListener { tap() }
        return t
    }

    private fun bind(t: CcTile, f: () -> Boolean) {
        upd.add { t.active = try { f() } catch (e: Exception) { false } }
    }

    fun refreshStates() {
        for (f in upd) f()
    }

    // ---------- susunan modul (tahan lalu geser) ----------

    private fun mod(pg: FrameLayout, id: String, v: View, sc: Int, sr: Int, dc: Int, dr: Int) {
        val box = WidgetBox(act)
        box.addView(v, LayoutParams(MP, MP))
        val m = Mod(id, box, sc, sr, dc, dr)
        box.onFire = { x, y -> lift(m, x, y) }
        box.onEvent = { e -> dragEv(m, e) }
        mods.add(m)
        put(pg, box, dc.toFloat(), dr.toFloat(), sc.toFloat(), sr.toFloat())
    }

    private fun overlap(a: Mod, b: Mod, c: Int, r: Int): Boolean =
        c < b.c + b.sc && b.c < c + a.sc && r < b.r + b.sr && b.r < r + a.sr

    private fun bebas(m: Mod, c: Int, r: Int): Boolean {
        if (c < 0 || r < 0 || c + m.sc > 4 || r + m.sr > rows8) return false
        for (o in mods) {
            if (o !== m && overlap(m, o, c, r)) return false
        }
        return true
    }

    private fun posisikan(m: Mod) {
        val lp = m.box.layoutParams as LayoutParams
        lp.leftMargin = mg + m.c * (u + gap)
        lp.topMargin = top0 + m.r * (u + gap)
        m.box.layoutParams = lp
    }

    private fun loadPos() {
        var ok = true
        for (m in mods) {
            val s = sp.getString("cc_" + m.id, null) ?: continue
            val p = s.split(",")
            val c = p.getOrNull(0)?.toIntOrNull()
            val r = p.getOrNull(1)?.toIntOrNull()
            if (c == null || r == null) {
                ok = false
            } else {
                m.c = c
                m.r = r
            }
        }
        for (m in mods) {
            if (m.c < 0 || m.r < 0 || m.c + m.sc > 4 || m.r + m.sr > rows8) ok = false
        }
        for (i in mods.indices) {
            for (j in i + 1 until mods.size) {
                if (overlap(mods[i], mods[j], mods[i].c, mods[i].r)) ok = false
            }
        }
        if (!ok) {
            for (m in mods) {
                m.c = m.dc
                m.r = m.dr
            }
        }
        for (m in mods) posisikan(m)
    }

    private fun guardar() {
        val ed = sp.edit()
        for (m in mods) ed.putString("cc_" + m.id, "${m.c},${m.r}")
        ed.apply()
    }

    private fun resetPos() {
        val ed = sp.edit()
        for (m in mods) ed.remove("cc_" + m.id)
        ed.apply()
        for (m in mods) pindah(m, m.dc, m.dr)
        toast("Susunan dikembalikan")
    }

    private fun lift(m: Mod, x: Float, y: Float) {
        dsx = x
        dsy = y
        m.box.parent?.requestDisallowInterceptTouchEvent(true)
        m.box.bringToFront()
        m.box.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        m.box.animate().scaleX(1.06f).scaleY(1.06f).alpha(0.92f).setDuration(160).start()
    }

    private fun dragEv(m: Mod, e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                m.box.translationX = e.rawX - dsx
                m.box.translationY = e.rawY - dsy
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> soltar(m)
        }
    }

    private fun pindah(m: Mod, c: Int, r: Int) {
        val v = m.box
        val cw = u + gap
        val oldX = mg + m.c * cw + v.translationX
        val oldY = top0 + m.r * cw + v.translationY
        m.c = c
        m.r = r
        posisikan(m)
        v.translationX = oldX - (mg + c * cw)
        v.translationY = oldY - (top0 + r * cw)
        v.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).alpha(1f)
            .setDuration(340).setInterpolator(ease).start()
    }

    private fun soltar(m: Mod) {
        val cw = (u + gap).toFloat()
        val vx = mg + m.c * cw + m.box.translationX
        val vy = top0 + m.r * cw + m.box.translationY
        val nc = Math.round((vx - mg) / cw).coerceIn(0, 4 - m.sc)
        val nr = Math.round((vy - top0) / cw).coerceIn(0, rows8 - m.sr)
        if (bebas(m, nc, nr)) {
            pindah(m, nc, nr)
        } else {
            val o = mods.firstOrNull { it !== m && it.c == nc && it.r == nr && it.sc == m.sc && it.sr == m.sr }
            if (o != null) {
                // Tukar posisi dengan modul seukuran
                pindah(o, m.c, m.r)
                pindah(m, nc, nr)
            } else {
                var bc = -1
                var br = -1
                var bd = Int.MAX_VALUE
                for (rr in 0..rows8 - m.sr) {
                    for (cc in 0..4 - m.sc) {
                        if (bebas(m, cc, rr)) {
                            val dd = (cc - nc) * (cc - nc) + (rr - nr) * (rr - nr)
                            if (dd < bd) {
                                bd = dd
                                bc = cc
                                br = rr
                            }
                        }
                    }
                }
                if (bc >= 0) pindah(m, bc, br) else pindah(m, m.c, m.r)
            }
        }
        guardar()
    }

    // ---------- status ----------

    private fun airOn() = Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

    private fun wifiOn(): Boolean = try {
        (act.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
    } catch (e: Exception) {
        false
    }

    private fun btOn(): Boolean = try {
        BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
    } catch (e: Exception) {
        false
    }

    private fun cellOn(): Boolean = try {
        act.getSystemService(TelephonyManager::class.java).simState == TelephonyManager.SIM_STATE_READY && !airOn()
    } catch (e: Exception) {
        false
    }

    private fun rotLocked() = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 1) == 0

    private fun dndOn(): Boolean = try {
        nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
    } catch (e: Exception) {
        false
    }

    private fun baca(i: Intent?) {
        if (i == null) return
        val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        pct = if (s > 0) l * 100 / s else l
        batTxt.text = "$pct%"
        batIcon.level = pct / 100f
        refreshStates()
    }

    private fun buildStatus() {
        val y = topPad + dp(16f)
        add(GlyphView(act, G.CELL), mg, y, dp(20f), dp(18f))
        carrier.text = try {
            act.getSystemService(TelephonyManager::class.java).networkOperatorName
        } catch (e: Exception) {
            ""
        }
        carrier.setTextColor(Color.WHITE)
        carrier.textSize = 16f
        carrier.typeface = Typeface.DEFAULT_BOLD
        add(carrier, mg + dp(28f), y - dp(3f), WC, WC)
        batTxt.setTextColor(Color.WHITE)
        batTxt.textSize = 16f
        batTxt.typeface = Typeface.DEFAULT_BOLD
        val lt = LayoutParams(WC, WC, Gravity.TOP or Gravity.END)
        lt.rightMargin = mg + dp(34f)
        lt.topMargin = y - dp(3f)
        addView(batTxt, lt)
        val li = LayoutParams(dp(28f), dp(18f), Gravity.TOP or Gravity.END)
        li.rightMargin = mg
        li.topMargin = y
        addView(batIcon, li)
    }

    // ---------- halaman utama (hati) ----------

    private fun buildMain(pg: FrameLayout) {
        val bb = 2 * u + gap
        val conn = FrameLayout(act)
        conn.background = GlassDrawable(30f * d, GlassDrawable.CC, d * 1.3f)
        val cd = (bb * 0.36f).toInt()
        val m = (bb * 0.09f).toInt()
        val g2 = (bb * 0.04f).toInt()
        val sd = (cd - g2) / 2
        val x2 = bb - m - cd
        val y2 = bb - m - cd

        val air = tile(G.AIRPLANE, cd) { buka(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) }
        bind(air) { airOn() }
        placeIn(conn, air, m, m, cd, cd)
        val hot = tile(G.HOTSPOT, cd) {
            val i = Intent()
            i.setClassName("com.android.settings", "com.android.settings.TetherSettings")
            buka(i, Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
        placeIn(conn, hot, x2, m, cd, cd)
        val wifi = tile(G.WIFI, cd) { panel(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS) }
        bind(wifi) { wifiOn() }
        placeIn(conn, wifi, m, y2, cd, cd)
        val cell = tile(G.CELL, sd) { panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIRELESS_SETTINGS) }
        bind(cell) { cellOn() }
        placeIn(conn, cell, x2, y2, sd, sd)
        val bt = tile(G.BT, sd) { buka(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        bind(bt) { btOn() }
        placeIn(conn, bt, x2 + sd + g2, y2, sd, sd)
        placeIn(conn, tile(G.LINK, sd) { buka(Intent(Settings.ACTION_NFC_SETTINGS)) }, x2, y2 + sd + g2, sd, sd)
        placeIn(conn, tile(G.TOWER, sd) { buka(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }, x2 + sd + g2, y2 + sd + g2, sd, sd)
        mod(pg, "conn", conn, 2, 2, 0, 0)

        // blok musik mini
        val mini = FrameLayout(act)
        mini.background = GlassDrawable(30f * d, GlassDrawable.CC, d * 1.3f)
        miniArt.scaleType = ImageView.ScaleType.CENTER_CROP
        miniArt.background = GlassDrawable(18f * d, GlassDrawable.CC, d * 1.2f)
        roundOutline(miniArt, 18f * d)
        placeIn(mini, miniArt, m, m, cd, cd)
        val aps = (bb * 0.22f).toInt()
        placeIn(mini, tile(G.AIRPLAY, aps) { buka(Intent(Settings.ACTION_CAST_SETTINGS)) }, bb - m - aps, m, aps, aps)
        miniTitle.setTextColor(Color.WHITE)
        miniTitle.textSize = 15f
        miniTitle.maxLines = 1
        miniTitle.text = "Tidak diputar"
        placeIn(mini, miniTitle, m, (bb * 0.52f).toInt(), bb - 2 * m, WC)
        val cs = (bb * 0.17f).toInt()
        val prev = GlyphView(act, G.PREV)
        prev.setOnClickListener { ctl(0) }
        placeIn(mini, prev, (bb * 0.24f).toInt() - cs / 2, (bb * 0.74f).toInt(), cs, cs)
        val play = GlyphView(act, G.PLAY)
        play.setOnClickListener { ctl(1) }
        miniPlay = play
        placeIn(mini, play, (bb * 0.5f).toInt() - cs / 2, (bb * 0.74f).toInt(), cs, cs)
        val next = GlyphView(act, G.NEXT)
        next.setOnClickListener { ctl(2) }
        placeIn(mini, next, (bb * 0.76f).toInt() - cs / 2, (bb * 0.74f).toInt(), cs, cs)
        mod(pg, "media", mini, 2, 2, 2, 0)

        // rotasi & mirror
        val rot = tile(G.ROT, u) {
            if (Settings.System.canWrite(act)) {
                try {
                    Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (rotLocked()) 1 else 0)
                } catch (e: Exception) {
                }
                refreshStates()
            } else {
                izinTulis()
            }
        }
        bind(rot) { rotLocked() }
        mod(pg, "rot", rot, 1, 1, 0, 2)
        mod(pg, "mirror", tile(G.MIRROR, u) { buka(Intent(Settings.ACTION_CAST_SETTINGS)) }, 1, 1, 1, 2)

        // fokus
        val fp = FrameLayout(act)
        val ms = (u * 0.72f).toInt()
        val moonBox = FrameLayout(act)
        moonBox.background = Ui.rounded(Ui.w(46), 999f)
        val moon = GlyphView(act, G.MOON)
        val mgl = (ms * 0.52f).toInt()
        moonBox.addView(moon, LayoutParams(mgl, mgl, Gravity.CENTER))
        val lpm = LayoutParams(ms, ms, Gravity.CENTER_VERTICAL or Gravity.START)
        lpm.leftMargin = (u * 0.14f).toInt()
        fp.addView(moonBox, lpm)
        val fr = LinearLayout(act)
        fr.gravity = Gravity.CENTER_VERTICAL
        val fl = tv("Fokus", 16f, Color.WHITE, true)
        val ud = GlyphView(act, G.UPDOWN)
        fr.addView(fl)
        fr.addView(ud, LinearLayout.LayoutParams(dp(18f), dp(18f)))
        val lpf = LayoutParams(WC, WC, Gravity.CENTER_VERTICAL or Gravity.START)
        lpf.leftMargin = (u * 0.14f).toInt() + ms + dp(12f)
        fp.addView(fr, lpf)
        upd.add {
            val on = dndOn()
            fp.background = if (on) Ui.rounded(Color.argb(245, 255, 255, 255), 999f) else GlassDrawable(999f, GlassDrawable.CC, d * 1.3f)
            val c = if (on) Color.argb(255, 40, 40, 44) else Color.WHITE
            fl.setTextColor(c)
            moon.tint = c
            ud.tint = c
        }
        fp.isClickable = true
        fp.setOnClickListener {
            try {
                if (nm.isNotificationPolicyAccessGranted) {
                    nm.setInterruptionFilter(
                        if (dndOn()) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    )
                    hd.postDelayed({ refreshStates() }, 300)
                } else {
                    toast("Izinkan akses Jangan Ganggu")
                    buka(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                }
            } catch (e: Exception) {
            }
        }
        mod(pg, "focus", fp, 2, 1, 0, 3)

        // slider kecerahan & volume
        val gs = (u * 0.5f).toInt()
        val br = SliderView(act, true, 32f * d)
        br.background = GlassDrawable(32f * d, GlassDrawable.CC, d * 1.3f)
        val sun = GlyphView(act, G.SUN)
        val lps = LayoutParams(gs, gs, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lps.bottomMargin = dp(14f)
        br.addView(sun, lps)
        br.onStart = { izinTulis() }
        br.onChange = { v ->
            try {
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v * 255).roundToInt().coerceIn(1, 255))
            } catch (e: Exception) {
            }
        }
        upd.add { br.value = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f }
        mod(pg, "bright", br, 1, 2, 2, 2)

        val vs = SliderView(act, true, 32f * d)
        vs.background = GlassDrawable(32f * d, GlassDrawable.CC, d * 1.3f)
        val spk = GlyphView(act, G.SPK)
        val lpv = LayoutParams(gs, gs, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lpv.bottomMargin = dp(14f)
        vs.addView(spk, lpv)
        vs.onChange = { v ->
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
            spk.kind = if (v <= 0.01f) G.MUTE else G.SPK
        }
        upd.add {
            val v = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            vs.value = v
            spk.kind = if (v <= 0.01f) G.MUTE else G.SPK
        }
        mod(pg, "vol", vs, 1, 2, 3, 2)

        // baris 5-6
        val torch = tile(G.TORCH, u) { toggleTorch() }
        bind(torch) { torchOn }
        mod(pg, "torch", torch, 1, 1, 0, 4)
        mod(pg, "qr", tile(G.QR, u) { buka(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }, 1, 1, 1, 4)
        val bat = tile(G.BATT, u) { buka(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        upd.add { bat.glyph.level = pct / 100f }
        mod(pg, "bat", bat, 1, 1, 2, 4)
        mod(pg, "rec", tile(G.REC, u) { screenshot() }, 1, 1, 3, 4)
        mod(pg, "contrast", tile(G.CONTRAST, u) { buka(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }, 1, 1, 0, 5)
        mod(pg, "shazam", tile(G.SHAZAM, u) { shazam() }, 1, 1, 1, 5)
        mod(pg, "sound", tile(G.SOUND, u) { buka(Intent(RecognizerIntent.ACTION_WEB_SEARCH)) }, 1, 1, 2, 5)
        mod(
            pg, "calc",
            tile(G.CALC, u) { buka(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR)) },
            1, 1, 3, 5
        )
        loadPos()
    }

    private fun toggleTorch() {
        val id = torchId
        if (id == null) {
            toast("Senter tidak tersedia")
            return
        }
        try {
            cm.setTorchMode(id, !torchOn)
        } catch (e: Exception) {
            toast("Tidak bisa menyalakan senter")
        }
    }

    private fun shazam() {
        val i = act.packageManager.getLaunchIntentForPackage("com.shazam.android")
        if (i == null) toast("Shazam belum terpasang") else buka(i)
    }

    // Tombol rekam = screenshot lewat layanan aksesibilitas
    private fun screenshot() {
        if (Build.VERSION.SDK_INT < 28) {
            toast("Perlu Android 9 atau lebih baru")
            return
        }
        val a = ZennAccess.inst
        if (a == null) {
            toast("Aktifkan aksesibilitas LauncherZenn dulu")
            buka(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        onClose()
        hd.postDelayed({
            a.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        }, 600)
    }

    // ---------- halaman musik ----------

    private fun media() {
        val c = try {
            act.getSystemService(MediaSessionManager::class.java)
                .getActiveSessions(ComponentName(act, NotifService::class.java)).firstOrNull()
        } catch (e: Exception) {
            null
        }
        ctrl = c
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val ps = c?.playbackState
        val playing = ps?.state == PlaybackState.STATE_PLAYING
        miniTitle.text = title ?: "Tidak diputar"
        bigTitle.text = title ?: "Tidak diputar"
        bigArtist.text = artist ?: ""
        miniArt.setImageBitmap(art)
        bigArt.setImageBitmap(art)
        miniPlay?.kind = if (playing) G.PAUSE else G.PLAY
        bigPlay?.kind = if (playing) G.PAUSE else G.PLAY
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        if (ps != null && dur > 0) {
            var pos = ps.position
            if (playing) pos += ((SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * ps.playbackSpeed).toLong()
            prog.value = (pos.toFloat() / dur).coerceIn(0f, 1f)
        } else {
            prog.value = 0f
        }
    }

    private fun ctl(a: Int) {
        val c = ctrl
        if (c == null) {
            toast("Belum ada musik. Pastikan akses notifikasi aktif")
            return
        }
        val t = c.transportControls
        when (a) {
            0 -> t.skipToPrevious()
            1 -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            else -> t.skipToNext()
        }
        hd.postDelayed({ media() }, 250)
    }

    private fun buildMedia(pg: FrameLayout) {
        val art = (sw * 0.62f).toInt()
        val ay = top0 + dp(10f)
        bigArt.scaleType = ImageView.ScaleType.CENTER_CROP
        bigArt.background = GlassDrawable(28f * d, GlassDrawable.CC, d * 1.3f)
        roundOutline(bigArt, 28f * d)
        placeIn(pg, bigArt, (sw - art) / 2, ay, art, art)
        bigTitle.setTextColor(Color.WHITE)
        bigTitle.textSize = 22f
        bigTitle.typeface = Typeface.DEFAULT_BOLD
        bigTitle.gravity = Gravity.CENTER
        bigTitle.maxLines = 1
        bigTitle.text = "Tidak diputar"
        placeIn(pg, bigTitle, mg, ay + art + dp(18f), sw - 2 * mg, WC)
        bigArtist.setTextColor(Ui.w(175))
        bigArtist.textSize = 17f
        bigArtist.gravity = Gravity.CENTER
        bigArtist.maxLines = 1
        placeIn(pg, bigArtist, mg, ay + art + dp(52f), sw - 2 * mg, WC)
        prog.background = GlassDrawable(3f * d, GlassDrawable.CC, d)
        prog.onStart = { false }
        placeIn(pg, prog, mg, ay + art + dp(92f), sw - 2 * mg, dp(6f))
        val cy = ay + art + dp(116f)
        val cx = sw / 2
        val prev = GlyphView(act, G.PREV)
        prev.setOnClickListener { ctl(0) }
        placeIn(pg, prev, cx - dp(104f), cy, dp(52f), dp(52f))
        val play = GlyphView(act, G.PLAY)
        play.setOnClickListener { ctl(1) }
        bigPlay = play
        placeIn(pg, play, cx - dp(32f), cy - dp(6f), dp(64f), dp(64f))
        val next = GlyphView(act, G.NEXT)
        next.setOnClickListener { ctl(2) }
        placeIn(pg, next, cx + dp(52f), cy, dp(52f), dp(52f))
        val vol = SliderView(act, false, 24f * d)
        vol.background = GlassDrawable(24f * d, GlassDrawable.CC, d * 1.3f)
        val spk = GlyphView(act, G.SPK)
        val lps = LayoutParams(dp(24f), dp(24f), Gravity.CENTER_VERTICAL or Gravity.START)
        lps.leftMargin = dp(16f)
        vol.addView(spk, lps)
        vol.onChange = { v ->
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
            spk.kind = if (v <= 0.01f) G.MUTE else G.SPK
        }
        upd.add {
            vol.value = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        }
        placeIn(pg, vol, mg, cy + dp(92f), sw - 2 * mg, dp(48f))
    }

    // ---------- halaman konektivitas ----------

    private fun buildConn(pg: FrameLayout) {
        val bw = (sw - 2 * mg - gap) / 2
        val bh = dp(92f)
        fun big(i: Int, kind: Int, title: String, st: (() -> Boolean)?, tap: () -> Unit) {
            val f = FrameLayout(act)
            val g = GlyphView(act, kind)
            val lg = LayoutParams(dp(34f), dp(34f), Gravity.CENTER_VERTICAL or Gravity.START)
            lg.leftMargin = dp(16f)
            f.addView(g, lg)
            val tx = LinearLayout(act)
            tx.orientation = LinearLayout.VERTICAL
            val t1 = tv(title, 16f, Color.WHITE, true)
            val t2 = tv("", 13f, Ui.w(170), false)
            tx.addView(t1)
            tx.addView(t2)
            val lt = LayoutParams(WC, WC, Gravity.CENTER_VERTICAL or Gravity.START)
            lt.leftMargin = dp(62f)
            f.addView(tx, lt)
            f.isClickable = true
            f.setOnClickListener { tap() }
            upd.add {
                val on = if (st == null) false else try { st() } catch (e: Exception) { false }
                f.background = if (on) Ui.rounded(Color.argb(245, 255, 255, 255), 26f * d) else GlassDrawable(26f * d, GlassDrawable.CC, d * 1.3f)
                val dk = Color.argb(255, 40, 40, 44)
                g.tint = if (on) dk else Color.WHITE
                t1.setTextColor(if (on) dk else Color.WHITE)
                t2.setTextColor(if (on) Color.argb(180, 40, 40, 44) else Ui.w(170))
                t2.text = if (st == null) "Atur" else if (on) "Aktif" else "Mati"
            }
            placeIn(pg, f, mg + (i % 2) * (bw + gap), top0 + (i / 2) * (bh + gap), bw, bh)
        }
        big(0, G.WIFI, "Wi‑Fi", { wifiOn() }) { panel(Settings.Panel.ACTION_WIFI, Settings.ACTION_WIFI_SETTINGS) }
        big(1, G.BT, "Bluetooth", { btOn() }) { buka(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        big(2, G.CELL, "Seluler", { cellOn() }) {
            panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIRELESS_SETTINGS)
        }
        big(3, G.AIRPLANE, "Mode pesawat", { airOn() }) { buka(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) }
        big(4, G.HOTSPOT, "Hotspot", null) {
            val i = Intent()
            i.setClassName("com.android.settings", "com.android.settings.TetherSettings")
            buka(i, Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
        big(5, G.LINK, "NFC", null) { buka(Intent(Settings.ACTION_NFC_SETTINGS)) }
    }

    // ---------- ikon halaman di kanan ----------

    private fun buildSide() {
        val ics = intArrayOf(G.HEART, G.MUSIC, G.TOWER)
        for (i in 0 until 3) {
            val g = GlyphView(act, ics[i])
            g.alpha = if (i == 0) 1f else 0.5f
            g.setOnClickListener { goPage(i) }
            side.add(g)
            val lp = LayoutParams(dp(30f), dp(30f), Gravity.TOP or Gravity.END)
            lp.rightMargin = dp(6f)
            lp.topMargin = top0 + ((u + gap) * 2.4f).toInt() + i * dp(54f)
            addView(g, lp)
        }
    }

    private fun goPage(i: Int) {
        if (i == cur) return
        val a = pages[cur]
        val b = pages[i]
        val dir = if (i > cur) 1 else -1
        a.animate().alpha(0f).translationY(-dir * dp(30f).toFloat()).setDuration(260).withEndAction {
            if (pages[cur] !== a) a.visibility = View.INVISIBLE
        }.start()
        b.visibility = View.VISIBLE
        b.alpha = 0f
        b.translationY = dir * dp(30f).toFloat()
        b.animate().alpha(1f).translationY(0f).setDuration(400).setInterpolator(ease).start()
        side[cur].animate().alpha(0.5f).setDuration(200).start()
        side[i].animate().alpha(1f).setDuration(200).start()
        cur = i
        refreshStates()
        media()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        baca(act.registerReceiver(bc, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
        try {
            cm.registerTorchCallback(torchCb, null)
        } catch (e: Exception) {
        }
        hd.post(poll)
    }

    override fun onDetachedFromWindow() {
        hd.removeCallbacks(poll)
        try {
            act.unregisterReceiver(bc)
        } catch (e: Exception) {
        }
        try {
            cm.unregisterTorchCallback(torchCb)
        } catch (e: Exception) {
        }
        super.onDetachedFromWindow()
    }
}
