package app.ringan.launcher

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.util.Xml
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import org.xmlpull.v1.XmlPullParser
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Halaman geser ringan: snap ke halaman terdekat, long-press = pengaturan
class Pager(ctx: Context) : HorizontalScrollView(ctx) {
    var pageW = 0
    var onPage: ((Int) -> Unit)? = null
    var onLong: (() -> Unit)? = null
    private var flung = false
    private var lastPage = -1

    private val det = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(e: MotionEvent) {
            onLong?.invoke()
        }
    })

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) flung = false
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        det.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) flung = false
        val r = super.onTouchEvent(e)
        val a = e.actionMasked
        if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && !flung) snap(0)
        return r
    }

    // Fling tidak meluncur bebas, langsung ke halaman berikutnya/sebelumnya
    override fun fling(velocityX: Int) {
        flung = true
        snap(velocityX)
    }

    private fun snap(v: Int) {
        if (pageW <= 0) return
        val maxPage = ((getChildAt(0)?.width ?: 0) / pageW - 1).coerceAtLeast(0)
        val cur = scrollX.toFloat() / pageW
        val t = when {
            v > 400 -> floor(cur).toInt() + 1
            v < -400 -> ceil(cur).toInt() - 1
            else -> cur.roundToInt()
        }.coerceIn(0, maxPage)
        smoothScrollTo(t * pageW, 0)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (pageW > 0) {
            val p = (l.toFloat() / pageW).roundToInt()
            if (p != lastPage) {
                lastPage = p
                onPage?.invoke(p)
            }
        }
    }
}

class MainActivity : Activity() {

    class App(val label: String, val pkg: String, val cls: String) {
        val key: String = "$pkg/$cls"
    }

    class Pack(val res: Resources, val pkg: String, val map: HashMap<String, String>)

    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private val WC = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var prefs: SharedPreferences
    private lateinit var root: LinearLayout
    private lateinit var pager: Pager
    private lateinit var content: LinearLayout
    private lateinit var dots: LinearLayout
    private lateinit var dock: LinearLayout

    private var apps: List<App> = emptyList()
    private var bitmaps: Map<String, Bitmap> = emptyMap()
    private var dockKeys: MutableList<String> = ArrayList()
    private var hal = 0
    private var lastW = 0
    private var lastH = 0

    @Volatile
    private var generasi = 0

    // Muat ulang kalau ada app dipasang/dihapus
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = refresh()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun bulat(warna: Int, r: Int) = GradientDrawable().apply {
        setColor(warna)
        cornerRadius = r.toFloat()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        dockKeys = (prefs.getString("dock", "") ?: "")
            .split("|").filter { it.isNotEmpty() }.toMutableList()

        pager = Pager(this).apply {
            onPage = { p ->
                hal = p
                tandaiTitik()
            }
            onLong = { pengaturan() }
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pager.addView(content, FrameLayout.LayoutParams(WC, MP))

        dots = LinearLayout(this).apply { gravity = Gravity.CENTER }
        dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = bulat(0x33FFFFFF, dp(28))
        }

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(24), 0, dp(12))
            addView(pager, LinearLayout.LayoutParams(MP, 0, 1f))
            addView(dots, LinearLayout.LayoutParams(MP, dp(16)))
            addView(dock, LinearLayout.LayoutParams(MP, dp(80)))
            // Sesuaikan dengan status bar & navigation bar
            setOnApplyWindowInsetsListener { v, ins ->
                v.setPadding(0, ins.systemWindowInsetTop, 0, ins.systemWindowInsetBottom)
                ins
            }
        }
        setContentView(root)

        // Susun ulang saat ukuran area halaman sudah diketahui
        pager.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            val w = r - l
            val h = b - t
            if (w != lastW || h != lastH) {
                lastW = w
                lastH = h
                pager.post { rebuild() }
            }
        }

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, f)
        }
        refresh()

        // Sekali saja: tawarkan jadi launcher default
        if (!prefs.getBoolean("asked", false) && !isDefault()) {
            prefs.edit().putBoolean("asked", true).apply()
            root.post { jadikanDefault() }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    // Tombol Home saat sudah di launcher = balik ke halaman pertama
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        pager.smoothScrollTo(0, 0)
    }

    // Launcher tidak keluar saat tombol back ditekan
    override fun onBackPressed() {}

    // ---------- Data & ikon (semua kerja berat di thread latar) ----------

    private fun refresh() {
        val gen = ++generasi
        val px = dp(prefs.getInt("size", 56))
        val pk = prefs.getString("pack", "") ?: ""
        Thread {
            val pm = packageManager
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(i, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map {
                    App(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name)
                }
                .sortedBy { it.label.lowercase() }
            val pack = if (pk.isNotEmpty()) muatPack(pk) else null
            val bm = HashMap<String, Bitmap>()
            for (a in list) bm[a.key] = ikonBitmap(a, pack, px)
            runOnUiThread {
                if (gen == generasi) {
                    apps = list
                    bitmaps = bm
                    if (!prefs.contains("dock")) {
                        dockKeys = dockAwal(list).toMutableList()
                        simpanDock()
                    } else if (dockKeys.retainAll(list.map { it.key }.toSet())) {
                        simpanDock()
                    }
                    rebuild()
                }
            }
        }.start()
    }

    // Baca appfilter.xml dari icon pack (standar ADW/Nova)
    private fun muatPack(pkg: String): Pack? {
        return try {
            val res = packageManager.getResourcesForApplication(pkg)
            val map = HashMap<String, String>()
            val id = res.getIdentifier("appfilter", "xml", pkg)
            val parser: XmlPullParser = if (id != 0) {
                res.getXml(id)
            } else {
                val p = Xml.newPullParser()
                p.setInput(res.assets.open("appfilter.xml"), null)
                p
            }
            var e = parser.eventType
            while (e != XmlPullParser.END_DOCUMENT) {
                if (e == XmlPullParser.START_TAG && parser.name == "item") {
                    val comp = parser.getAttributeValue(null, "component")
                    val dr = parser.getAttributeValue(null, "drawable")
                    if (comp != null && dr != null) {
                        val cn = ComponentName.unflattenFromString(
                            comp.substringAfter("{", "").substringBefore("}")
                        )
                        if (cn != null && !map.containsKey(cn.flattenToString())) {
                            map[cn.flattenToString()] = dr
                        }
                    }
                }
                e = parser.next()
            }
            Pack(res, pkg, map)
        } catch (e: Exception) {
            null
        }
    }

    // Ikon digambar sekali ke bitmap supaya scroll tidak berat
    private fun ikonBitmap(a: App, pack: Pack?, px: Int): Bitmap {
        var d: Drawable? = null
        if (pack != null) {
            val nm = pack.map[a.key]
            if (nm != null) {
                var id = pack.res.getIdentifier(nm, "drawable", pack.pkg)
                if (id == 0) id = pack.res.getIdentifier(nm, "mipmap", pack.pkg)
                if (id != 0) {
                    d = try {
                        pack.res.getDrawable(id, null)
                    } catch (e: Exception) {
                        null
                    }
                }
            }
        }
        val dr: Drawable = d ?: try {
            packageManager.getActivityIcon(ComponentName(a.pkg, a.cls))
        } catch (e: Exception) {
            packageManager.defaultActivityIcon
        }
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        dr.setBounds(0, 0, px, px)
        dr.draw(Canvas(b))
        // Bitmap hardware: tidak memakan heap Java, gambar lebih cepat
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                val h = b.copy(Bitmap.Config.HARDWARE, false)
                if (h != null) {
                    b.recycle()
                    return h
                }
            } catch (e: Exception) {
            }
        }
        return b
    }

    // Dock awal: telepon, pesan, browser, kamera (kalau ada)
    private fun dockAwal(list: List<App>): List<String> {
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
            Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        )
        val hasil = ArrayList<String>()
        for (i in intents) {
            val p = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName ?: continue
            val a = list.firstOrNull { it.pkg == p } ?: continue
            if (a.key !in hasil) hasil.add(a.key)
        }
        return hasil
    }

    private fun simpanDock() {
        prefs.edit().putString("dock", dockKeys.joinToString("|")).apply()
    }

    // ---------- Tampilan ----------

    private fun rebuild() {
        val w = pager.width
        val h = pager.height
        if (w == 0 || h == 0 || apps.isEmpty()) return

        val cols = prefs.getInt("cols", 4)
        val labels = prefs.getBoolean("labels", true)
        val iconPx = min(dp(prefs.getInt("size", 56)), (w - dp(16)) / cols - dp(8))

        val oldW = pager.pageW
        val keep = if (oldW > 0) (pager.scrollX.toFloat() / oldW).roundToInt() else 0

        val dockApps = dockKeys.mapNotNull { k -> apps.firstOrNull { it.key == k } }
        val daftar = apps.filter { it.key !in dockKeys }

        val cellH = iconPx + dp(16) + if (labels) dp(24) else 0
        val rows = max(1, (h - dp(8)) / cellH)
        val pages = max(1, ceil(daftar.size / (rows * cols).toFloat()).toInt())

        content.removeAllViews()
        for (p in 0 until pages) {
            content.addView(
                buatHalaman(daftar, p, rows, cols, iconPx, labels),
                LinearLayout.LayoutParams(w, MP)
            )
        }
        pager.pageW = w

        // Dock: 4 slot, tanpa nama
        dock.removeAllViews()
        val lp = LinearLayout.LayoutParams(MP, iconPx + dp(28))
        lp.setMargins(dp(14), dp(4), dp(14), dp(10))
        dock.layoutParams = lp
        for (i in 0 until 4) {
            val v = if (i < dockApps.size) sel(dockApps[i], iconPx, false) else View(this)
            dock.addView(v, LinearLayout.LayoutParams(0, MP, 1f))
        }

        hal = min(keep, pages - 1)
        buatTitik(pages)
        if (hal > 0) pager.postDelayed({ pager.scrollTo(hal * w, 0) }, 60)
    }

    private fun buatHalaman(
        daftar: List<App>, p: Int, rows: Int, cols: Int, iconPx: Int, labels: Boolean
    ): LinearLayout {
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        page.setPadding(dp(8), dp(4), dp(8), dp(4))
        for (r in 0 until rows) {
            val row = LinearLayout(this)
            for (c in 0 until cols) {
                val i = p * rows * cols + r * cols + c
                val cell = if (i < daftar.size) sel(daftar[i], iconPx, labels) else View(this)
                row.addView(cell, LinearLayout.LayoutParams(0, MP, 1f))
            }
            page.addView(row, LinearLayout.LayoutParams(MP, 0, 1f))
        }
        return page
    }

    private fun sel(a: App, iconPx: Int, label: Boolean): View {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { buka(a) }
            setOnLongClickListener {
                menu(a)
                true
            }
            // Efek tekan sederhana (tanpa ripple biar ringan)
            setOnTouchListener { view, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> view.alpha = 0.6f
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.alpha = 1f
                }
                false
            }
        }
        v.addView(ImageView(this).apply { setImageBitmap(bitmaps[a.key]) }, LinearLayout.LayoutParams(iconPx, iconPx))
        if (label) {
            val t = TextView(this).apply {
                text = a.label
                setTextColor(Color.WHITE)
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dp(2), 0, dp(2), 0)
                setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
            }
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(4)
            v.addView(t, lp)
        }
        return v
    }

    private fun buatTitik(n: Int) {
        dots.removeAllViews()
        if (n < 2) return
        for (i in 0 until n) {
            val v = View(this)
            v.background = bulat(Color.WHITE, dp(3))
            val lp = LinearLayout.LayoutParams(dp(6), dp(6))
            lp.setMargins(dp(4), 0, dp(4), 0)
            dots.addView(v, lp)
        }
        tandaiTitik()
    }

    private fun tandaiTitik() {
        for (i in 0 until dots.childCount) {
            dots.getChildAt(i).alpha = if (i == hal) 1f else 0.4f
        }
    }

    // ---------- Aksi ----------

    private fun buka(a: App) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(a.pkg, a.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            refresh()
        }
    }

    private fun mulai(i: Intent) {
        try {
            startActivity(i)
        } catch (e: Exception) {
            toast("Tidak bisa dibuka")
        }
    }

    private fun menu(a: App) {
        val didock = a.key in dockKeys
        val item = arrayOf(if (didock) "Lepas dari dock" else "Taruh di dock", "Info app", "Hapus app")
        AlertDialog.Builder(this).setTitle(a.label).setItems(item) { _, w ->
            when (w) {
                0 -> {
                    if (didock) {
                        dockKeys.remove(a.key)
                        simpanDock()
                        rebuild()
                    } else if (dockKeys.size >= 4) {
                        toast("Dock penuh (maks 4)")
                    } else {
                        dockKeys.add(a.key)
                        simpanDock()
                        rebuild()
                    }
                }
                1 -> mulai(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
                2 -> mulai(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)))
            }
        }.show()
    }

    private fun isDefault(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == packageName
    }

    private fun jadikanDefault() {
        if (isDefault()) {
            toast("Sudah jadi launcher default")
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (e: Exception) {
            mulai(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
    }

    private fun namaPack(): String {
        val p = prefs.getString("pack", "") ?: ""
        if (p.isEmpty()) return "Bawaan"
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
        } catch (e: Exception) {
            "Bawaan"
        }
    }

    private fun pilihPack() {
        val aksi = arrayOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.anddoes.launcher.THEME")
        val daftar = LinkedHashMap<String, String>()
        for (s in aksi) {
            for (ri in packageManager.queryIntentActivities(Intent(s), 0)) {
                val p = ri.activityInfo.packageName
                if (!daftar.containsKey(p)) daftar[p] = ri.loadLabel(packageManager).toString()
            }
        }
        if (daftar.isEmpty()) {
            toast("Belum ada icon pack terpasang")
            return
        }
        val pk = ArrayList(daftar.keys)
        val nama = arrayOf("Bawaan sistem") + daftar.values.toTypedArray()
        AlertDialog.Builder(this).setTitle("Pilih icon pack").setItems(nama) { _, w ->
            prefs.edit().putString("pack", if (w == 0) "" else pk[w - 1]).apply()
            refresh()
        }.show()
    }

    // Pengaturan: tahan lama di area kosong
    private fun pengaturan() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))

        fun slider(judul: String, mn: Int, mx: Int, nilai: Int, simpan: (Int) -> Unit) {
            val t = TextView(this)
            t.text = "$judul: $nilai"
            t.setPadding(0, dp(12), 0, 0)
            val s = SeekBar(this)
            s.max = mx - mn
            s.progress = nilai - mn
            s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    t.text = "$judul: ${p + mn}"
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}

                override fun onStopTrackingTouch(sb: SeekBar?) {
                    simpan((sb?.progress ?: 0) + mn)
                }
            })
            box.addView(t)
            box.addView(s)
        }

        slider("Ukuran ikon (dp)", 40, 72, prefs.getInt("size", 56)) {
            prefs.edit().putInt("size", it).apply()
            refresh()
        }
        slider("Jumlah kolom", 3, 6, prefs.getInt("cols", 4)) {
            prefs.edit().putInt("cols", it).apply()
            rebuild()
        }

        val cb = CheckBox(this)
        cb.text = "Tampilkan nama app"
        cb.isChecked = prefs.getBoolean("labels", true)
        cb.setOnCheckedChangeListener { _, c ->
            prefs.edit().putBoolean("labels", c).apply()
            rebuild()
        }
        box.addView(cb)

        var dlg: AlertDialog? = null

        val bp = Button(this)
        bp.text = "Icon pack: " + namaPack()
        bp.setOnClickListener {
            dlg?.dismiss()
            pilihPack()
        }
        box.addView(bp)

        val bd = Button(this)
        bd.text = if (isDefault()) "Sudah jadi launcher default" else "Jadikan launcher default"
        bd.setOnClickListener {
            dlg?.dismiss()
            jadikanDefault()
        }
        box.addView(bd)

        val sv = ScrollView(this)
        sv.addView(box)
        dlg = AlertDialog.Builder(this)
            .setTitle("Pengaturan")
            .setView(sv)
            .setPositiveButton("Tutup", null)
            .show()
    }
}
