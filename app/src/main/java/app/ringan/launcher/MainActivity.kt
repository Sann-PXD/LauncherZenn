package app.ringan.launcher

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Xml
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.xmlpull.v1.XmlPullParser
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : Activity() {

    companion object {
        const val SRC_HOME = 0
        const val SRC_DOCK = 1
        const val SRC_LIB = 2
        const val SRC_FOLDER = 3
    }

    class App(
        val label: String,
        val pkg: String,
        val cls: String,
        val user: UserHandle,
        val serial: Long,
        val mine: Boolean,
        val cat: String
    ) {
        val key: String = if (mine) "$pkg/$cls" else "$pkg/$cls@$serial"
        val component: ComponentName
            get() = ComponentName(pkg, cls)
    }

    class Pack(val res: Resources, val pkg: String, val map: HashMap<String, String>)

    // Rujukan item yang disentuh/digeser
    class Ref(
        val type: Int,
        val key: String,
        val src: Int,
        val item: Item? = null,
        val folder: Item? = null
    )

    // Hasil hit-test saat drop: kind 0 = tidak ada, 1 = halaman, 2 = dock
    class Drop(
        val kind: Int,
        val page: Int = 0,
        val target: Item? = null,
        val after: Boolean = false,
        val folder: Boolean = false,
        val dockIndex: Int = 0
    )

    class Aksi(val teks: String, val merah: Boolean, val fn: () -> Unit)
    class Tile(val emoji: String, val teks: String, val fn: () -> Unit)

    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private val WC = ViewGroup.LayoutParams.WRAP_CONTENT
    private val urutanKategori = listOf(
        "Sosial", "Game", "Musik", "Video", "Foto",
        "Produktivitas", "Berita", "Peta & Navigasi", "Lainnya"
    )

    private lateinit var prefs: SharedPreferences
    private lateinit var frame: FrameLayout
    private lateinit var overlay: FrameLayout
    private lateinit var root: LinearLayout
    private lateinit var pager: Pager
    private lateinit var content: LinearLayout
    private lateinit var dots: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var searchBox: EditText
    private lateinit var libBox: LinearLayout
    private lateinit var libPage: PageView

    private var tata = Tata()
    private var apps: List<App> = emptyList()
    private val appMap = HashMap<String, App>()
    private var bitmaps: Map<String, Bitmap> = emptyMap()

    private var hal = 0
    private var navInset = 0
    private var frameX = 0
    private var frameY = 0
    private var lastW = 0
    private var lastH = 0
    private val tmp = IntArray(2)

    @Volatile
    private var generasi = 0
    private var paused = false
    private var firstResume = true

    // Geometri grid
    private var cols = 4
    private var rows = 6
    private var labelsOn = true
    private var gridPadX = 0
    private var gridPadY = 0
    private var cellW = 0
    private var cellH = 0
    private var iconPx = 0
    private var dockIcon = 0
    private val pageSlots = HashMap<Int, List<Slot>>()
    private val cellViews = HashMap<String, View>()
    private val posNew = HashMap<String, FloatArray>()

    // Drag
    private var dragging = false
    private var dragRef: Ref? = null
    private var ghost: View? = null
    private var ghostSize = 0
    private var dragSrcView: View? = null
    private var hoverView: View? = null
    private var edgeDir = 0
    private var rebuildTertunda = false
    private var suppressClick = false

    // Overlay
    private var menuScrim: View? = null
    private var menuCard: View? = null
    private var menuAnchor: View? = null
    private var folderScrim: View? = null
    private var folderPanel: View? = null
    private var folderTitle: TextView? = null
    private var sheetBox: LinearLayout? = null
    private var sheetScrim: View? = null

    // Widget foto
    private var photoView: PhotoWidget? = null
    private var photoBmp: Bitmap? = null
    private var photoIdx = 0
    private var widW = 0
    private var widH = 0

    private val refreshRun = Runnable { refresh() }

    // Pantau app dipasang/dihapus di semua profil (termasuk klon)
    private val cb = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String?, u: UserHandle?) = jadwalRefresh()
        override fun onPackageAdded(p: String?, u: UserHandle?) = jadwalRefresh()
        override fun onPackageChanged(p: String?, u: UserHandle?) = jadwalRefresh()
        override fun onPackagesAvailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = jadwalRefresh()
        override fun onPackagesUnavailable(p: Array<out String>?, u: UserHandle?, r: Boolean) = jadwalRefresh()
    }

    private val edgeRun = object : Runnable {
        override fun run() {
            if (!dragging || edgeDir == 0) return
            val cur = pager.halaman()
            val lastHome = tata.pages.size - 1
            var target = cur + edgeDir
            if (edgeDir > 0 && cur == lastHome) {
                // Tahan di tepi kanan halaman terakhir = bikin sheet baru
                if (tata.pages[lastHome].isEmpty()) return
                tambahHalamanLive()
                target = lastHome + 1
            }
            if (target < 0 || target > tata.pages.size - 1) return
            pager.go(target, 380L)
            frame.postDelayed(this, 800)
        }
    }

    private val photoRun = object : Runnable {
        override fun run() {
            val n = fotoList().size
            if (n > 1 && !paused && photoView != null) {
                photoIdx = (photoIdx + 1) % n
                muatFoto(photoIdx)
            }
            frame.postDelayed(this, 7000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun kolom() = prefs.getInt("cols", 4).coerceIn(3, 6)

    private fun baris() = prefs.getInt("rows", 6).coerceIn(4, 8)

    private fun jadwalRefresh() {
        if (::frame.isInitialized) {
            frame.removeCallbacks(refreshRun)
            frame.postDelayed(refreshRun, 500)
        }
    }

    private fun ukurFrame() {
        frame.getLocationOnScreen(tmp)
        frameX = tmp[0]
        frameY = tmp[1]
    }

    // ---------- Siklus hidup ----------

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        val saved = prefs.getString("tata", null)
        if (saved != null) {
            val t = Tata.fromJson(saved)
            if (t != null) tata = t
        }

        pager = Pager(this)
        pager.onPage = { p ->
            hal = p
            tandaiTitik()
            if (p != tata.pages.size) tutupKeyboard()
        }
        pager.onLong = { sheetUtama() }
        content = LinearLayout(this)
        content.orientation = LinearLayout.HORIZONTAL
        pager.addView(content, FrameLayout.LayoutParams(WC, MP))

        // Halaman App Library (dibuat sekali)
        searchBox = EditText(this)
        searchBox.hint = "Cari app"
        searchBox.setHintTextColor(0x99FFFFFF.toInt())
        searchBox.setTextColor(Color.WHITE)
        searchBox.textSize = 15f
        searchBox.setSingleLine(true)
        searchBox.imeOptions = EditorInfo.IME_ACTION_SEARCH
        searchBox.background = Ui.rounded(0x33FFFFFF, dp(14).toFloat())
        searchBox.setPadding(dp(16), dp(11), dp(16), dp(11))
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                isiLibrary()
            }
        })
        // Enter = buka hasil pertama
        searchBox.setOnEditorActionListener { _, _, _ ->
            val q = searchBox.text.toString().trim().lowercase()
            val first = if (q.isEmpty()) null else apps.firstOrNull { it.label.lowercase().contains(q) }
            if (first != null) buka(first, null)
            true
        }
        libBox = LinearLayout(this)
        libBox.orientation = LinearLayout.VERTICAL
        val libRoot = LinearLayout(this)
        libRoot.orientation = LinearLayout.VERTICAL
        libRoot.setPadding(dp(12), dp(14), dp(12), dp(28))
        libRoot.addView(searchBox, LinearLayout.LayoutParams(MP, WC))
        libRoot.addView(libBox, LinearLayout.LayoutParams(MP, WC))
        val sv = ScrollView(this)
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.isVerticalScrollBarEnabled = false
        sv.addView(libRoot)
        libPage = PageView(this)
        libPage.setBackgroundColor(0x55000000)
        libPage.addView(sv, FrameLayout.LayoutParams(MP, MP))

        // Tombol cari + titik halaman
        val pill = TextView(this)
        pill.text = "🔍  Cari"
        pill.setTextColor(Color.WHITE)
        pill.textSize = 12f
        pill.gravity = Gravity.CENTER
        pill.setPadding(dp(18), 0, dp(18), 0)
        pill.background = Ui.rounded(0x40FFFFFF, dp(15).toFloat())
        pill.setOnClickListener { keLibrary(true) }
        dots = LinearLayout(this)
        dots.gravity = Gravity.CENTER
        val ind = LinearLayout(this)
        ind.orientation = LinearLayout.VERTICAL
        ind.gravity = Gravity.CENTER_HORIZONTAL
        ind.addView(pill, LinearLayout.LayoutParams(WC, dp(30)))
        ind.addView(dots, LinearLayout.LayoutParams(WC, dp(18)))

        dock = LinearLayout(this)
        dock.gravity = Gravity.CENTER
        dock.background = Ui.rounded(0x33FFFFFF, dp(28).toFloat())

        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(0, dp(32), 0, dp(12))
        root.addView(pager, LinearLayout.LayoutParams(MP, 0, 1f))
        root.addView(ind, LinearLayout.LayoutParams(MP, WC))
        root.addView(dock, LinearLayout.LayoutParams(MP, dp(80)))

        overlay = FrameLayout(this)
        frame = FrameLayout(this)
        frame.addView(root, FrameLayout.LayoutParams(MP, MP))
        frame.addView(overlay, FrameLayout.LayoutParams(MP, MP))
        // Sesuaikan dengan status bar & navigation bar
        frame.setOnApplyWindowInsetsListener { _, ins ->
            navInset = ins.systemWindowInsetBottom
            root.setPadding(0, ins.systemWindowInsetTop + dp(8), 0, ins.systemWindowInsetBottom + dp(8))
            ins
        }
        setContentView(frame)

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

        getSystemService(LauncherApps::class.java).registerCallback(cb)
        refresh()

        // Sekali saja: tawarkan jadi launcher default
        if (!prefs.getBoolean("asked", false) && !isDefault()) {
            prefs.edit().putBoolean("asked", true).apply()
            frame.post { jadikanDefault() }
        }
    }

    override fun onResume() {
        super.onResume()
        paused = false
        frame.removeCallbacks(photoRun)
        frame.postDelayed(photoRun, 7000)
        if (!firstResume) zoomMasuk()
        firstResume = false
    }

    override fun onPause() {
        paused = true
        frame.removeCallbacks(photoRun)
        super.onPause()
    }

    override fun onDestroy() {
        getSystemService(LauncherApps::class.java).unregisterCallback(cb)
        super.onDestroy()
    }

    // Tombol Home saat sudah di launcher = tutup panel & balik ke halaman pertama
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        tutupMenu()
        tutupFolder(false)
        tutupSheet(false)
        tutupKeyboard()
        pager.go(0)
    }

    override fun onBackPressed() {
        if (menuCard != null) {
            tutupMenu()
        } else if (folderPanel != null) {
            tutupFolder(true)
        } else if (sheetBox != null) {
            tutupSheet(true)
        } else if (pager.halaman() != 0) {
            pager.go(0)
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2 && resultCode == RESULT_OK && data != null) {
            val list = ArrayList<Uri>()
            val cd = data.clipData
            if (cd != null) {
                for (i in 0 until cd.itemCount) list.add(cd.getItemAt(i).uri)
            } else if (data.data != null) {
                list.add(data.data!!)
            }
            if (list.isEmpty()) return
            for (u in list) {
                try {
                    contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e: Exception) {
                }
            }
            prefs.edit().putString("fotos", list.joinToString("|")).apply()
            photoIdx = 0
            photoBmp = null
            muatFoto(0)
        }
    }

    // ---------- Animasi masuk/keluar app ----------

    private fun zoomMasuk() {
        root.animate().cancel()
        root.scaleX = 1.12f
        root.scaleY = 1.12f
        root.alpha = 0f
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320)
            .setInterpolator(DecelerateInterpolator(2f)).start()
    }

    private fun animKeluar() {
        root.animate().cancel()
        root.animate().scaleX(1.12f).scaleY(1.12f).alpha(0f).setDuration(280)
            .setInterpolator(AccelerateInterpolator(1.2f)).start()
        // Jaga-jaga kalau app gagal terbuka
        root.postDelayed({ if (!paused) pulihHome() }, 1200)
    }

    private fun pulihHome() {
        root.animate().cancel()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200).start()
    }

    // ---------- Data & ikon (kerja berat di thread latar) ----------

    private fun refresh() {
        val gen = ++generasi
        val px = dp(prefs.getInt("size", 56))
        val pk = prefs.getString("pack", "") ?: ""
        val dens = resources.displayMetrics.densityDpi
        Thread {
            val la = getSystemService(LauncherApps::class.java)
            val um = getSystemService(UserManager::class.java)
            val me = Process.myUserHandle()
            val list = ArrayList<App>()
            val infos = HashMap<String, LauncherActivityInfo>()
            for (u in um.userProfiles) {
                try {
                    val serial = um.getSerialNumberForUser(u)
                    val mine = u == me
                    for (info in la.getActivityList(null, u)) {
                        val cn = info.componentName
                        if (mine && cn.packageName == packageName) continue
                        var cat = "Lainnya"
                        if (Build.VERSION.SDK_INT >= 26) cat = kategori(info.applicationInfo.category)
                        var lbl = info.label.toString()
                        if (!mine) lbl += " (Klon)"
                        val a = App(lbl, cn.packageName, cn.className, u, serial, mine, cat)
                        list.add(a)
                        infos[a.key] = info
                    }
                } catch (e: Exception) {
                }
            }
            list.sortBy { it.label.lowercase() }
            val pack = if (pk.isNotEmpty()) muatPack(pk) else null
            val bm = HashMap<String, Bitmap>()
            for (a in list) bm[a.key] = ikonBitmap(a, infos[a.key], pack, px, dens)
            runOnUiThread {
                if (gen == generasi) selesaiRefresh(list, bm)
            }
        }.start()
    }

    private fun selesaiRefresh(list: List<App>, bm: Map<String, Bitmap>) {
        apps = list
        appMap.clear()
        for (a in list) appMap[a.key] = a
        bitmaps = bm
        if (list.isNotEmpty()) rekonsiliasi(list)
        rebuild()
    }

    // Samakan tata letak dengan app yang terpasang
    private fun rekonsiliasi(list: List<App>) {
        val valid = HashSet<String>()
        for (a in list) valid.add(a.key)
        if (!prefs.contains("tata")) tata.dock = dockAwal(list).toMutableList()
        tata.dock.retainAll(valid)
        for (pg in tata.pages) {
            val it2 = pg.iterator()
            while (it2.hasNext()) {
                val item = it2.next()
                if (item.type == Item.APP && item.id !in valid) {
                    it2.remove()
                } else if (item.type == Item.FOLDER) {
                    item.keys.retainAll(valid)
                }
            }
        }
        tata.cleanFolders()
        if (tata.pages.isEmpty()) tata.pages.add(ArrayList())
        val placed = tata.placedKeys()
        for (a in list) {
            // App baru masuk ke halaman terakhir (kecuali yang sudah dihapus dari layar utama)
            if (a.key !in placed && a.key !in tata.removed) {
                tata.pages[tata.pages.size - 1].add(Item(Item.APP, a.key))
            }
        }
        simpanTata()
    }

    private fun simpanTata() {
        tata.normalize(kolom(), baris())
        prefs.edit().putString("tata", tata.toJson()).apply()
    }

    private fun kategori(c: Int): String = when (c) {
        ApplicationInfo.CATEGORY_GAME -> "Game"
        ApplicationInfo.CATEGORY_AUDIO -> "Musik"
        ApplicationInfo.CATEGORY_VIDEO -> "Video"
        ApplicationInfo.CATEGORY_IMAGE -> "Foto"
        ApplicationInfo.CATEGORY_SOCIAL -> "Sosial"
        ApplicationInfo.CATEGORY_NEWS -> "Berita"
        ApplicationInfo.CATEGORY_MAPS -> "Peta & Navigasi"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Produktivitas"
        else -> "Lainnya"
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
    private fun ikonBitmap(a: App, info: LauncherActivityInfo?, pack: Pack?, px: Int, dens: Int): Bitmap {
        var d: Drawable? = null
        if (pack != null && a.mine) {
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
        // App klon memakai ikon bawaan sistem (ada lencana klon)
        val dr: Drawable = d ?: try {
            info!!.getBadgedIcon(dens)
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
            val a = list.firstOrNull { it.mine && it.pkg == p } ?: continue
            if (a.key !in hasil) hasil.add(a.key)
        }
        return hasil
    }

    // ---------- Susun tampilan ----------

    private fun rebuild() {
        if (dragging) {
            rebuildTertunda = true
            return
        }
        val w = pager.width
        val h = pager.height
        if (w == 0 || h == 0 || apps.isEmpty()) return

        cols = kolom()
        rows = baris()
        labelsOn = prefs.getBoolean("labels", true)
        tata.normalize(cols, rows)
        if (tata.pages.isEmpty()) tata.pages.add(ArrayList())

        gridPadX = dp(8)
        gridPadY = dp(6)
        cellW = (w - 2 * gridPadX) / cols
        cellH = (h - 2 * gridPadY) / rows
        val want = dp(prefs.getInt("size", 56))
        val batasH = cellH - (if (labelsOn) dp(26) else dp(8))
        iconPx = max(dp(32), min(want, min(cellW - dp(10), batasH)))
        dockIcon = max(dp(32), min(want, cellW - dp(10)))

        val oldW = pager.pageW
        val keep = if (oldW > 0) (pager.scrollX.toFloat() / oldW).roundToInt() else hal
        val old = HashMap<String, FloatArray>(posNew)
        posNew.clear()
        cellViews.clear()
        pageSlots.clear()
        photoView = null

        content.removeAllViews()
        for (p in 0 until tata.pages.size) {
            val page = PageView(this)
            val slots = tata.flow(tata.pages[p], cols, rows).first
            pageSlots[p] = slots
            for (s in slots) {
                val v = buatItem(s)
                val inset = if (s.item.type == Item.WIDGET) dp(4) else 0
                val left = gridPadX + s.col * cellW
                val top = gridPadY + s.row * cellH
                val lp = FrameLayout.LayoutParams(s.spanC * cellW - 2 * inset, s.spanR * cellH - 2 * inset)
                lp.leftMargin = left + inset
                lp.topMargin = top + inset
                page.addView(v, lp)
                cellViews[s.item.id] = v
                posNew[s.item.id] = floatArrayOf(p.toFloat(), left.toFloat(), top.toFloat())
                // Item yang berpindah posisi meluncur halus ke tempat barunya
                val o = old[s.item.id]
                if (o != null && o[0] == p.toFloat() && (o[1] != left.toFloat() || o[2] != top.toFloat())) {
                    v.translationX = o[1] - left
                    v.translationY = o[2] - top
                    v.animate().translationX(0f).translationY(0f).setDuration(300)
                        .setInterpolator(DecelerateInterpolator(1.8f)).start()
                }
            }
            content.addView(page, LinearLayout.LayoutParams(w, MP))
        }
        content.addView(libPage, LinearLayout.LayoutParams(w, MP))
        pager.pageW = w

        // Dock: 4 slot, tanpa nama
        dock.removeAllViews()
        val dlp = LinearLayout.LayoutParams(MP, dockIcon + dp(26))
        dlp.setMargins(dp(14), dp(4), dp(14), dp(6))
        dock.layoutParams = dlp
        val dockApps = tata.dock.mapNotNull { appMap[it] }
        for (i in 0 until 4) {
            val v: View = if (i < dockApps.size) sel(dockApps[i], dockIcon, false, SRC_DOCK, null) else View(this)
            dock.addView(v, LinearLayout.LayoutParams(0, MP, 1f))
        }

        isiLibrary()
        hal = max(0, min(keep, tata.pages.size))
        buatTitik(tata.pages.size + 1)
        if (hal > 0) pager.postDelayed({ pager.scrollTo(hal * w, 0) }, 60)
        pager.post { pager.efek() }
    }

    private fun buatItem(s: Slot): View {
        val item = s.item
        if (item.type == Item.APP) {
            val a = appMap[item.id] ?: return View(this)
            return sel(a, iconPx, labelsOn, SRC_HOME, null)
        }
        if (item.type == Item.FOLDER) return buatFolder(item)
        return buatWidget(s)
    }

    private fun label(t: String): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.setTextColor(Color.WHITE)
        tv.textSize = 11f
        tv.maxLines = 1
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.gravity = Gravity.CENTER
        tv.setPadding(dp(2), 0, dp(2), 0)
        tv.setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
        return tv
    }

    private fun sel(a: App, px: Int, showLabel: Boolean, src: Int, folder: Item?): LinearLayout {
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        val img = ImageView(this)
        img.setImageBitmap(bitmaps[a.key])
        v.addView(img, LinearLayout.LayoutParams(px, px))
        if (showLabel) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(4)
            v.addView(label(a.label), lp)
        }
        v.setOnClickListener {
            if (!suppressClick) buka(a, img)
            suppressClick = false
        }
        v.setOnTouchListener(CellTouch(Ref(Item.APP, a.key, src, null, folder)))
        return v
    }

    private fun folderBitmaps(f: Item): List<Bitmap?> {
        val l = ArrayList<Bitmap?>()
        for (k in f.keys) {
            if (l.size >= 4) break
            l.add(bitmaps[k])
        }
        return l
    }

    private fun buatFolder(f: Item): View {
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        val ic = FolderIconView(this, folderBitmaps(f))
        v.addView(ic, LinearLayout.LayoutParams(iconPx, iconPx))
        if (labelsOn) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(4)
            v.addView(label(f.name), lp)
        }
        v.setOnClickListener {
            if (!suppressClick) bukaFolder(f, ic)
            suppressClick = false
        }
        v.setOnTouchListener(CellTouch(Ref(Item.FOLDER, f.id, SRC_HOME, f, null)))
        return v
    }

    private fun buatWidget(s: Slot): View {
        val w = PhotoWidget(this, dp(22).toFloat())
        widW = s.spanC * cellW - dp(8)
        widH = s.spanR * cellH - dp(8)
        photoView = w
        w.tampil(photoBmp, false)
        w.setOnClickListener {
            if (!suppressClick) pilihFoto()
            suppressClick = false
        }
        w.setOnTouchListener(CellTouch(Ref(Item.WIDGET, "photo", SRC_HOME, s.item, null)))
        if (photoBmp == null) muatFoto(photoIdx)
        return w
    }

    private fun buatTitik(n: Int) {
        dots.removeAllViews()
        if (n < 2) return
        for (i in 0 until n) {
            val v = View(this)
            v.background = Ui.rounded(Color.WHITE, dp(3).toFloat())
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

    // ---------- App Library & pencarian ----------

    private fun headerLib(t: String): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.textSize = 13f
        tv.setTextColor(0xCCFFFFFF.toInt())
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.setPadding(dp(4), dp(14), 0, dp(4))
        return tv
    }

    private fun isiLibrary() {
        if (pager.pageW <= 0 || iconPx <= 0) return
        libBox.removeAllViews()
        val n = kolom()
        val cw = (pager.pageW - dp(24)) / n
        val q = searchBox.text.toString().trim().lowercase()
        if (q.isNotEmpty()) {
            val hasil = apps.filter { it.label.lowercase().contains(q) }
            if (hasil.isEmpty()) {
                libBox.addView(headerLib("Tidak ditemukan"))
            } else {
                gridLib(hasil, cw, n)
            }
            return
        }
        val grup = LinkedHashMap<String, MutableList<App>>()
        for (nm in urutanKategori) grup[nm] = ArrayList()
        for (a in apps) grup.getOrPut(a.cat) { ArrayList() }.add(a)
        for (e in grup.entries) {
            if (e.value.isEmpty()) continue
            libBox.addView(headerLib(e.key))
            gridLib(e.value, cw, n)
        }
    }

    private fun gridLib(l: List<App>, cw: Int, n: Int) {
        var row: LinearLayout? = null
        for ((i, a) in l.withIndex()) {
            if (i % n == 0) {
                row = LinearLayout(this)
                libBox.addView(row, LinearLayout.LayoutParams(MP, WC))
            }
            row!!.addView(sel(a, iconPx, true, SRC_LIB, null), LinearLayout.LayoutParams(cw, iconPx + dp(40)))
        }
    }

    private fun keLibrary(fokus: Boolean) {
        pager.go(tata.pages.size, 380L)
        if (fokus) {
            pager.postDelayed({
                searchBox.requestFocus()
                getSystemService(InputMethodManager::class.java)
                    .showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT)
            }, 380)
        }
    }

    private fun tutupKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(searchBox.windowToken, 0)
        searchBox.clearFocus()
    }

    // ---------- Sentuhan: tahan = menu, geser setelah tahan = pindahkan ----------

    inner class CellTouch(private val ref: Ref) : View.OnTouchListener {
        private var sx = 0f
        private var sy = 0f
        private var fired = false
        private var drag = false
        private var lp: Runnable? = null
        private val slop = ViewConfiguration.get(this@MainActivity).scaledTouchSlop

        private fun batal(v: View) {
            lp?.let { v.removeCallbacks(it) }
            lp = null
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX
                    sy = e.rawY
                    fired = false
                    drag = false
                    suppressClick = false
                    val r = Runnable {
                        fired = true
                        suppressClick = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        if (ref.type != Item.WIDGET) {
                            v.animate().scaleX(1.1f).scaleY(1.1f).setDuration(140).start()
                        }
                        tampilMenu(v, ref)
                    }
                    lp = r
                    v.postDelayed(r, 380)
                }
                MotionEvent.ACTION_MOVE -> {
                    val d = hypot(e.rawX - sx, e.rawY - sy)
                    if (!fired) {
                        if (d > slop) batal(v)
                    } else if (!drag) {
                        if (d > slop * 1.5f && ref.src != SRC_FOLDER && ref.type != Item.WIDGET) {
                            drag = true
                            mulaiDrag(v, ref, e.rawX, e.rawY)
                        }
                    } else {
                        geserDrag(e.rawX, e.rawY)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    batal(v)
                    if (drag) {
                        drag = false
                        selesaiDrag(e.rawX, e.rawY, e.actionMasked == MotionEvent.ACTION_CANCEL)
                    } else if (fired && ref.type != Item.WIDGET) {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                    }
                }
            }
            return false
        }
    }

    private fun mulaiDrag(v: View, ref: Ref, rx: Float, ry: Float) {
        tutupMenu()
        ukurFrame()
        dragRef = ref
        dragging = true
        dragSrcView = v
        val size = (iconPx * 1.15f).toInt()
        val g: View = if (ref.type == Item.FOLDER) {
            FolderIconView(this, folderBitmaps(ref.item!!))
        } else {
            val iv = ImageView(this)
            iv.setImageBitmap(bitmaps[ref.key])
            iv
        }
        ghostSize = size
        overlay.addView(g, FrameLayout.LayoutParams(size, size))
        ghost = g
        g.scaleX = 0.8f
        g.scaleY = 0.8f
        g.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        posGhost(rx, ry)
        v.animate().cancel()
        v.scaleX = 1f
        v.scaleY = 1f
        v.alpha = 0.25f
    }

    private fun posGhost(rx: Float, ry: Float) {
        val g = ghost ?: return
        g.x = rx - frameX - ghostSize / 2f
        g.y = ry - frameY - ghostSize / 2f
    }

    private fun geserDrag(rx: Float, ry: Float) {
        posGhost(rx, ry)
        val fx = rx - frameX
        val dir = if (fx < dp(36)) -1 else if (fx > frame.width - dp(36)) 1 else 0
        if (dir != edgeDir) {
            frame.removeCallbacks(edgeRun)
            edgeDir = dir
            if (dir != 0) frame.postDelayed(edgeRun, 500)
        }
        // Sorot target folder
        val d = hitTest(rx, ry)
        var hv: View? = null
        if (d.kind == 1 && d.folder && d.target != null) hv = cellViews[d.target.id]
        if (hv !== hoverView) {
            hoverView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start()
            hv?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(120)?.start()
            hoverView = hv
        }
    }

    private fun selesaiDrag(rx: Float, ry: Float, batal: Boolean) {
        frame.removeCallbacks(edgeRun)
        edgeDir = 0
        hoverView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(100)?.start()
        hoverView = null
        val ref = dragRef
        dragRef = null
        dragging = false
        val g = ghost
        ghost = null
        if (g != null) {
            g.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(160)
                .withEndAction { overlay.removeView(g) }.start()
        }
        dragSrcView?.alpha = 1f
        dragSrcView = null
        if (ref != null && !batal) {
            val d = hitTest(rx, ry)
            if (d.kind != 0) terapkanDrop(ref, d)
        }
        if (rebuildTertunda) {
            rebuildTertunda = false
            rebuild()
        }
    }

    // Tentukan di mana item dijatuhkan: dock, atau posisi di halaman
    private fun hitTest(rx: Float, ry: Float): Drop {
        val dl = IntArray(2)
        dock.getLocationOnScreen(dl)
        if (ry >= dl[1] - dp(10) && ry <= dl[1] + dock.height + dp(10) && rx >= dl[0] && rx <= dl[0] + dock.width) {
            val idx = ((rx - dl[0]) / (dock.width / 4f)).toInt().coerceIn(0, 3)
            return Drop(2, dockIndex = idx)
        }
        val pl = IntArray(2)
        pager.getLocationOnScreen(pl)
        if (ry < pl[1] || ry > pl[1] + pager.height) return Drop(0)
        val pw = pager.pageW
        if (pw <= 0) return Drop(0)
        val ax = pager.scrollX + (rx - pl[0])
        val p = (ax / pw).toInt()
        if (p < 0 || p >= tata.pages.size) return Drop(0)
        val lx = ax - p * pw
        val ly = ry - pl[1]
        val slots = pageSlots[p] ?: return Drop(0)
        val dr = dragRef
        val myId = if (dr == null) "" else if (dr.type == Item.FOLDER) dr.item!!.id else dr.key
        for (s in slots) {
            val l = gridPadX + s.col * cellW
            val t = gridPadY + s.row * cellH
            val r = l + s.spanC * cellW
            val b = t + s.spanR * cellH
            if (lx >= l && lx < r && ly >= t && ly < b) {
                if (s.item.id == myId) return Drop(0)
                if (s.item.type == Item.WIDGET) return Drop(1, p, s.item, ly > (t + b) / 2f)
                val cx = (lx - l) / cellW
                val cy = (ly - t) / cellH
                val tengah = cx in 0.22f..0.78f && cy in 0.1f..0.75f
                val bisaFolder = dr != null && dr.type == Item.APP &&
                    (s.item.type == Item.APP || s.item.type == Item.FOLDER)
                return Drop(1, p, s.item, cx >= 0.5f, tengah && bisaFolder)
            }
        }
        return Drop(1, p)
    }

    private fun terapkanDrop(ref: Ref, d: Drop) {
        if (d.kind == 2) {
            if (ref.type != Item.APP) {
                toast("Folder tidak bisa ditaruh di dock")
                return
            }
            val sudah = ref.key in tata.dock
            if (!sudah && tata.dock.size >= 4) {
                toast("Dock penuh (maks 4)")
                return
            }
            tata.removeKey(ref.key)
            tata.removed.remove(ref.key)
            val i = min(d.dockIndex, tata.dock.size)
            tata.dock.add(i, ref.key)
        } else if (d.kind == 1) {
            val page = tata.pages[d.page]
            val moving: Item
            if (ref.type == Item.FOLDER) {
                if (d.folder) return
                val fi = ref.item!!
                for (pg in tata.pages) pg.remove(fi)
                moving = fi
            } else {
                tata.removeKey(ref.key)
                tata.removed.remove(ref.key)
                moving = Item(Item.APP, ref.key)
            }
            val t = d.target
            val ti = if (t != null) page.indexOf(t) else -1
            if (d.folder && t != null && ti >= 0 && ref.type == Item.APP) {
                if (t.type == Item.FOLDER) {
                    t.keys.add(ref.key)
                } else {
                    // Dua app bertumpuk = folder baru
                    val f = Item(Item.FOLDER, "f" + System.currentTimeMillis())
                    f.name = "Folder"
                    f.keys.add(t.id)
                    f.keys.add(ref.key)
                    page[ti] = f
                }
            } else {
                val idx = if (ti >= 0) (if (d.after) ti + 1 else ti) else page.size
                page.add(idx, moving)
            }
        } else {
            return
        }
        tata.cleanFolders()
        simpanTata()
        rebuild()
    }

    // ---------- Menu tahan (popup) ----------

    private fun tampilMenu(anchor: View, ref: Ref) {
        tutupMenu()
        val a: App? = if (ref.type == Item.APP) appMap[ref.key] else null
        val m = ArrayList<Aksi>()
        if (ref.type == Item.APP && a != null) {
            if (ref.src == SRC_HOME || ref.src == SRC_DOCK) {
                m.add(Aksi("Hapus dari layar utama", false) { hapusDariHome(ref.key) })
            }
            if (ref.src == SRC_FOLDER) {
                m.add(Aksi("Keluarkan dari folder", false) { keluarkan(ref) })
            }
            if (ref.src == SRC_LIB) {
                m.add(Aksi("Tambah ke layar utama", false) { tambahKeHome(ref.key) })
            }
            m.add(Aksi("Info app", false) { infoApp(a) })
            m.add(Aksi("Hapus app", true) { hapusApp(a) })
        } else if (ref.type == Item.FOLDER && ref.item != null) {
            val f = ref.item
            m.add(Aksi("Ubah nama", false) { ubahNama(f, null) })
            m.add(Aksi("Bubarkan folder", true) { bubarkan(f) })
        } else if (ref.type == Item.WIDGET) {
            m.add(Aksi("Ganti foto", false) { pilihFoto() })
            m.add(Aksi("Hapus widget", true) { hapusWidget() })
        }
        if (m.isEmpty()) return

        val cw = dp(220)
        val rh = dp(48)
        val ch = rh * m.size
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = Ui.rounded(0xF22C2C2E.toInt(), dp(16).toFloat())
        card.elevation = dp(10).toFloat()
        for ((i, ak) in m.withIndex()) {
            val tv = TextView(this)
            tv.text = ak.teks
            tv.textSize = 15f
            tv.setTextColor(if (ak.merah) 0xFFFF453A.toInt() else Color.WHITE)
            tv.gravity = Gravity.CENTER_VERTICAL
            tv.setPadding(dp(18), 0, dp(18), 0)
            tv.setOnClickListener {
                tutupMenu()
                ak.fn()
            }
            card.addView(tv, LinearLayout.LayoutParams(MP, rh))
            if (i < m.size - 1) {
                val dv = View(this)
                dv.setBackgroundColor(0x22FFFFFF)
                card.addView(dv, LinearLayout.LayoutParams(MP, 1))
            }
        }

        ukurFrame()
        anchor.getLocationOnScreen(tmp)
        val ax = tmp[0] - frameX + anchor.width / 2
        val ay = tmp[1] - frameY
        val x = max(dp(10), min(ax - cw / 2, frame.width - cw - dp(10)))
        val below = ay + anchor.height + ch + dp(20) < frame.height - navInset
        val y = if (below) ay + anchor.height + dp(6) else ay - ch - dp(6)

        val sc = View(this)
        sc.setOnClickListener { tutupMenu() }
        overlay.addView(sc, FrameLayout.LayoutParams(MP, MP))
        menuScrim = sc
        val lp = FrameLayout.LayoutParams(cw, WC)
        lp.leftMargin = x
        lp.topMargin = max(dp(10), y)
        overlay.addView(card, lp)
        menuCard = card
        menuAnchor = anchor
        card.pivotX = (ax - x).toFloat()
        card.pivotY = if (below) 0f else ch.toFloat()
        card.scaleX = 0.6f
        card.scaleY = 0.6f
        card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(200)
            .setInterpolator(DecelerateInterpolator(1.8f)).start()
    }

    private fun tutupMenu() {
        menuScrim?.let { overlay.removeView(it) }
        menuCard?.let { overlay.removeView(it) }
        menuScrim = null
        menuCard = null
        menuAnchor?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(120)?.start()
        menuAnchor = null
    }

    private fun hapusDariHome(key: String) {
        tata.removeKey(key)
        tata.removed.add(key)
        simpanTata()
        rebuild()
    }

    private fun tambahKeHome(key: String) {
        tata.removeKey(key)
        tata.removed.remove(key)
        tata.pages[tata.pages.size - 1].add(Item(Item.APP, key))
        simpanTata()
        rebuild()
        toast("Ditambahkan ke layar utama")
    }

    private fun keluarkan(ref: Ref) {
        val f = ref.folder ?: return
        val pi = tata.pageOf(f)
        tata.removeKey(ref.key)
        val page = if (pi >= 0) tata.pages[pi] else tata.pages[tata.pages.size - 1]
        val fi = page.indexOf(f)
        page.add(if (fi >= 0) fi + 1 else page.size, Item(Item.APP, ref.key))
        tutupFolder(false)
        simpanTata()
        rebuild()
    }

    private fun bubarkan(f: Item) {
        val pi = tata.pageOf(f)
        if (pi < 0) return
        val page = tata.pages[pi]
        val i = page.indexOf(f)
        page.removeAt(i)
        var k = i
        for (key in f.keys) {
            page.add(k, Item(Item.APP, key))
            k++
        }
        simpanTata()
        rebuild()
    }

    private fun ubahNama(f: Item, titleView: TextView?) {
        val et = EditText(this)
        et.setText(f.name)
        et.setSelection(et.text.length)
        AlertDialog.Builder(this)
            .setTitle("Nama folder")
            .setView(et)
            .setPositiveButton("Simpan") { _, _ ->
                f.name = et.text.toString().trim().ifEmpty { "Folder" }
                titleView?.text = f.name
                simpanTata()
                rebuild()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun infoApp(a: App) {
        try {
            getSystemService(LauncherApps::class.java).startAppDetailsActivity(a.component, a.user, null, null)
        } catch (e: Exception) {
            toast("Tidak bisa dibuka")
        }
    }

    private fun hapusApp(a: App) {
        val i = Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))
        if (!a.mine) i.putExtra("android.intent.extra.USER", a.user)
        try {
            startActivity(i)
        } catch (e: Exception) {
            toast("Tidak bisa menghapus app ini")
        }
    }

    // ---------- Folder (panel yang membesar dari ikon) ----------

    private fun bukaFolder(f: Item, anchor: View) {
        tutupFolder(false)
        val sc = View(this)
        sc.setBackgroundColor(0x77000000)
        sc.alpha = 0f
        sc.setOnClickListener { tutupFolder(true) }
        overlay.addView(sc, FrameLayout.LayoutParams(MP, MP))
        folderScrim = sc
        sc.animate().alpha(1f).setDuration(220).start()

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = Ui.rounded(0xD92C2C2E.toInt(), dp(30).toFloat())
        panel.setPadding(dp(14), dp(14), dp(14), dp(18))
        panel.isClickable = true

        val title = TextView(this)
        title.text = f.name
        title.textSize = 16f
        title.setTextColor(Color.WHITE)
        title.typeface = Typeface.DEFAULT_BOLD
        title.gravity = Gravity.CENTER
        title.setPadding(0, 0, 0, dp(10))
        title.setOnClickListener { ubahNama(f, title) }
        folderTitle = title
        panel.addView(title, LinearLayout.LayoutParams(MP, WC))

        val per = 3
        val cw = dp(86)
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        var n = 0
        var row: LinearLayout? = null
        for (k in f.keys) {
            val a = appMap[k] ?: continue
            if (n % per == 0) {
                row = LinearLayout(this)
                grid.addView(row, LinearLayout.LayoutParams(WC, WC))
            }
            row!!.addView(sel(a, dp(52), true, SRC_FOLDER, f), LinearLayout.LayoutParams(cw, dp(92)))
            n++
        }
        val baris = ceil(n / per.toFloat()).toInt()
        val tinggi = min(baris * dp(92), resources.displayMetrics.heightPixels * 55 / 100)
        val scroll = ScrollView(this)
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(grid)
        panel.addView(scroll, LinearLayout.LayoutParams(per * cw, tinggi))

        overlay.addView(panel, FrameLayout.LayoutParams(WC, WC, Gravity.CENTER))
        folderPanel = panel
        panel.alpha = 0f
        panel.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                panel.viewTreeObserver.removeOnPreDrawListener(this)
                ukurFrame()
                anchor.getLocationOnScreen(tmp)
                val acx = tmp[0] + anchor.width / 2f - frameX
                val acy = tmp[1] + anchor.height / 2f - frameY
                panel.pivotX = acx - panel.left
                panel.pivotY = acy - panel.top
                panel.scaleX = 0.2f
                panel.scaleY = 0.2f
                panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320)
                    .setInterpolator(DecelerateInterpolator(2f)).start()
                return true
            }
        })
    }

    private fun tutupFolder(anim: Boolean) {
        val p = folderPanel
        val sc = folderScrim
        folderPanel = null
        folderScrim = null
        folderTitle = null
        if (p == null && sc == null) return
        if (!anim) {
            if (p != null) overlay.removeView(p)
            if (sc != null) overlay.removeView(sc)
            return
        }
        sc?.animate()?.alpha(0f)?.setDuration(200)?.withEndAction { overlay.removeView(sc) }?.start()
        p?.animate()?.scaleX(0.2f)?.scaleY(0.2f)?.alpha(0f)?.setDuration(240)
            ?.setInterpolator(AccelerateInterpolator(1.4f))
            ?.withEndAction { overlay.removeView(p) }?.start()
    }

    // ---------- Bottom sheet (tahan layar kosong) ----------

    private fun judul(t: String): TextView {
        val tv = TextView(this)
        tv.text = t
        tv.textSize = 18f
        tv.setTextColor(Color.WHITE)
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.setPadding(dp(4), 0, 0, dp(12))
        return tv
    }

    private fun sheetUtama() {
        if (dragging || sheetBox != null || menuCard != null || folderPanel != null) return
        pager.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.addView(judul("LauncherZenn"))
        val t = listOf(
            Tile("➕", "Tambah sheet") {
                tutupSheet(true)
                tambahHalaman()
            },
            Tile("🗑️", "Hapus sheet kosong") {
                tutupSheet(true)
                hapusKosong()
            },
            Tile("🖼️", "Widget foto") {
                tutupSheet(true)
                tambahWidgetFoto()
            },
            Tile("🔍", "Cari app") {
                tutupSheet(true)
                keLibrary(true)
            },
            Tile("🎨", "Icon pack") {
                tutupSheet(true)
                pilihPack()
            },
            Tile("⚙️", "Pengaturan") {
                bukaSheet(viewPengaturan())
            }
        )
        for (r in 0 until 2) {
            val row = LinearLayout(this)
            for (k in 0 until 3) row.addView(tileView(t[r * 3 + k]))
            c.addView(row, LinearLayout.LayoutParams(MP, WC))
        }
        bukaSheet(c)
    }

    private fun tileView(t: Tile): View {
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        v.background = Ui.rounded(0x26FFFFFF, dp(18).toFloat())
        v.setPadding(dp(6), dp(8), dp(6), dp(8))
        val e = TextView(this)
        e.text = t.emoji
        e.textSize = 26f
        e.gravity = Gravity.CENTER
        val l = TextView(this)
        l.text = t.teks
        l.textSize = 11.5f
        l.setTextColor(Color.WHITE)
        l.gravity = Gravity.CENTER
        l.maxLines = 2
        v.addView(e, LinearLayout.LayoutParams(MP, WC))
        v.addView(l, LinearLayout.LayoutParams(MP, WC))
        v.setOnClickListener { t.fn() }
        val lp = LinearLayout.LayoutParams(0, dp(92), 1f)
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        v.layoutParams = lp
        return v
    }

    private fun bukaSheet(content: View) {
        val lama = sheetBox
        if (lama != null) {
            // Ganti isi sheet dengan transisi halus
            lama.removeViewAt(1)
            content.alpha = 0f
            lama.addView(content)
            content.animate().alpha(1f).setDuration(200).start()
            return
        }
        val sc = View(this)
        sc.setBackgroundColor(0x77000000)
        sc.alpha = 0f
        sc.setOnClickListener { tutupSheet(true) }
        overlay.addView(sc, FrameLayout.LayoutParams(MP, MP))
        sheetScrim = sc
        sc.animate().alpha(1f).setDuration(240).start()

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = Ui.topRounded(0xF01C1C1E.toInt(), dp(28).toFloat())
        box.setPadding(dp(16), dp(10), dp(16), navInset + dp(16))
        box.isClickable = true
        val handle = View(this)
        handle.background = Ui.rounded(0x55FFFFFF, dp(2).toFloat())
        val hp = LinearLayout.LayoutParams(dp(40), dp(4))
        hp.gravity = Gravity.CENTER_HORIZONTAL
        hp.bottomMargin = dp(12)
        box.addView(handle, hp)
        box.addView(content)
        overlay.addView(box, FrameLayout.LayoutParams(MP, WC, Gravity.BOTTOM))
        sheetBox = box
        box.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                box.viewTreeObserver.removeOnPreDrawListener(this)
                box.translationY = box.height.toFloat()
                box.animate().translationY(0f).setDuration(360)
                    .setInterpolator(DecelerateInterpolator(2.2f)).start()
                return true
            }
        })
    }

    private fun tutupSheet(anim: Boolean) {
        val box = sheetBox ?: return
        val sc = sheetScrim
        sheetBox = null
        sheetScrim = null
        if (!anim) {
            overlay.removeView(box)
            if (sc != null) overlay.removeView(sc)
            return
        }
        sc?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction { overlay.removeView(sc) }?.start()
        box.animate().translationY(box.height.toFloat()).setDuration(260)
            .setInterpolator(AccelerateInterpolator(1.5f))
            .withEndAction { overlay.removeView(box) }.start()
    }

    // ---------- Pengaturan ----------

    private fun kartu(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = Ui.rounded(0x1FFFFFFF, dp(16).toFloat())
        c.setPadding(dp(16), dp(12), dp(16), dp(12))
        val lp = LinearLayout.LayoutParams(MP, WC)
        lp.bottomMargin = dp(8)
        c.layoutParams = lp
        return c
    }

    private fun kartuSlider(judul: String, mn: Int, mx: Int, nilai: Int, simpan: (Int) -> Unit): View {
        val card = kartu()
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        val t = TextView(this)
        t.text = judul
        t.setTextColor(Color.WHITE)
        t.textSize = 14f
        val vt = TextView(this)
        vt.text = nilai.toString()
        vt.setTextColor(0xCCFFFFFF.toInt())
        vt.textSize = 14f
        bar.addView(t, LinearLayout.LayoutParams(0, WC, 1f))
        bar.addView(vt, LinearLayout.LayoutParams(WC, WC))
        val s = SeekBar(this)
        s.max = mx - mn
        s.progress = nilai - mn
        s.progressTintList = ColorStateList.valueOf(0xFF0A84FF.toInt())
        s.thumbTintList = ColorStateList.valueOf(Color.WHITE)
        s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, u: Boolean) {
                vt.text = (p + mn).toString()
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}

            override fun onStopTrackingTouch(sb: SeekBar?) {
                simpan((sb?.progress ?: 0) + mn)
            }
        })
        card.addView(bar)
        card.addView(s)
        return card
    }

    private fun kartuSwitch(judul: String, nilai: Boolean, simpan: (Boolean) -> Unit): View {
        val card = kartu()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(this)
        t.text = judul
        t.setTextColor(Color.WHITE)
        t.textSize = 14f
        val sw = Switch(this)
        sw.isChecked = nilai
        sw.setOnCheckedChangeListener { _, c -> simpan(c) }
        row.addView(t, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(sw, LinearLayout.LayoutParams(WC, WC))
        card.addView(row)
        return card
    }

    private fun kartuTombol(judul: String, nilai: String, aksi: () -> Unit): View {
        val card = kartu()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(this)
        t.text = judul
        t.setTextColor(Color.WHITE)
        t.textSize = 14f
        val vt = TextView(this)
        vt.text = "$nilai  ›"
        vt.setTextColor(0xCCFFFFFF.toInt())
        vt.textSize = 14f
        row.addView(t, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(vt, LinearLayout.LayoutParams(WC, WC))
        card.addView(row)
        card.setOnClickListener { aksi() }
        return card
    }

    private fun viewPengaturan(): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(judul("Pengaturan"))
        box.addView(kartuSlider("Ukuran ikon (dp)", 40, 72, prefs.getInt("size", 56)) {
            prefs.edit().putInt("size", it).apply()
            refresh()
        })
        box.addView(kartuSlider("Jumlah kolom", 3, 6, kolom()) {
            prefs.edit().putInt("cols", it).apply()
            simpanTata()
            rebuild()
        })
        box.addView(kartuSlider("Jumlah baris", 4, 8, baris()) {
            prefs.edit().putInt("rows", it).apply()
            simpanTata()
            rebuild()
        })
        box.addView(kartuSwitch("Tampilkan nama app", prefs.getBoolean("labels", true)) {
            prefs.edit().putBoolean("labels", it).apply()
            rebuild()
        })
        box.addView(kartuTombol("Icon pack", namaPack()) {
            tutupSheet(true)
            pilihPack()
        })
        box.addView(kartuTombol("Launcher default", if (isDefault()) "Aktif" else "Belum") {
            tutupSheet(true)
            jadikanDefault()
        })
        val sv = ScrollView(this)
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.addView(box)
        sv.layoutParams = LinearLayout.LayoutParams(MP, resources.displayMetrics.heightPixels * 55 / 100)
        return sv
    }

    // ---------- Sheet / halaman ----------

    private fun tambahHalaman() {
        tata.pages.add(ArrayList())
        simpanTata()
        rebuild()
        pager.postDelayed({ pager.go(tata.pages.size - 1, 420L) }, 120)
        toast("Sheet ditambahkan")
    }

    // Tambah halaman saat sedang drag tanpa membangun ulang tampilan
    private fun tambahHalamanLive() {
        tata.pages.add(ArrayList())
        prefs.edit().putString("tata", tata.toJson()).apply()
        content.addView(PageView(this), content.childCount - 1, LinearLayout.LayoutParams(pager.pageW, MP))
        pageSlots[tata.pages.size - 1] = emptyList()
        buatTitik(tata.pages.size + 1)
        pager.efek()
    }

    private fun hapusKosong() {
        var n = 0
        val it2 = tata.pages.iterator()
        while (it2.hasNext()) {
            val pg = it2.next()
            if (pg.isEmpty() && tata.pages.size > 1) {
                it2.remove()
                n++
            }
        }
        if (n == 0) {
            toast("Tidak ada sheet kosong")
        } else {
            simpanTata()
            rebuild()
            toast("$n sheet kosong dihapus")
        }
    }

    // ---------- Widget foto ----------

    private fun fotoList(): List<Uri> {
        val s = prefs.getString("fotos", "") ?: ""
        return s.split("|").filter { it.isNotEmpty() }.map { Uri.parse(it) }
    }

    private fun tambahWidgetFoto() {
        if (tata.pages.any { pg -> pg.any { it.type == Item.WIDGET } }) {
            toast("Widget foto sudah ada")
            return
        }
        val p = min(pager.halaman(), tata.pages.size - 1)
        tata.pages[p].add(0, Item(Item.WIDGET, "photo"))
        simpanTata()
        rebuild()
        if (fotoList().isEmpty()) pilihFoto()
    }

    private fun hapusWidget() {
        for (pg in tata.pages) pg.removeAll { it.type == Item.WIDGET }
        photoView = null
        simpanTata()
        rebuild()
    }

    @Suppress("DEPRECATION")
    private fun pilihFoto() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "image/*"
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try {
            startActivityForResult(i, 2)
        } catch (e: Exception) {
            toast("Galeri tidak tersedia")
        }
    }

    private fun muatFoto(idx: Int) {
        val l = fotoList()
        if (l.isEmpty()) {
            photoBmp = null
            photoView?.tampil(null, false)
            return
        }
        val u = l[idx % l.size]
        val ww = max(widW, 200)
        val hh = max(widH, 200)
        Thread {
            val b = dekode(u, ww, hh)
            runOnUiThread {
                if (b != null) {
                    photoBmp = b
                    photoView?.tampil(b, true)
                }
            }
        }.start()
    }

    // Decode foto hemat memori (diperkecil + putar sesuai EXIF)
    private fun dekode(u: Uri, w: Int, h: Int): Bitmap? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1
            while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = s
            o2.inPreferredConfig = Bitmap.Config.RGB_565
            val b = contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o2) }
                ?: return null
            var deg = 0
            try {
                contentResolver.openInputStream(u)?.use { st ->
                    deg = when (ExifInterface(st).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                        6 -> 90
                        3 -> 180
                        8 -> 270
                        else -> 0
                    }
                }
            } catch (e: Exception) {
            }
            if (deg == 0) {
                b
            } else {
                val mx = Matrix()
                mx.postRotate(deg.toFloat())
                Bitmap.createBitmap(b, 0, 0, b.width, b.height, mx, true)
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Buka app, launcher default, icon pack ----------

    private fun buka(a: App, v: View?) {
        tutupKeyboard()
        tutupFolder(false)
        val la = getSystemService(LauncherApps::class.java)
        var rect: Rect? = null
        var opts: Bundle? = null
        if (v != null && v.width > 0) {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            rect = Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
            // App terbuka membesar dari ikon (clip reveal), mirip iPhone
            val ao = if (Build.VERSION.SDK_INT >= 23) {
                ActivityOptions.makeClipRevealAnimation(v, 0, 0, v.width, v.height)
            } else {
                ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height)
            }
            opts = ao.toBundle()
        }
        try {
            la.startMainActivity(a.component, a.user, rect, opts)
            animKeluar()
        } catch (e: Exception) {
            try {
                val i = Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(a.component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i, opts)
                animKeluar()
            } catch (e2: Exception) {
                toast("Tidak bisa membuka app")
                jadwalRefresh()
            }
        }
    }

    private fun isDefault(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val ri = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == packageName
    }

    @Suppress("DEPRECATION")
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
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } catch (e2: Exception) {
                toast("Buka Pengaturan > Aplikasi default > Aplikasi Home")
            }
        }
    }

    @Suppress("DEPRECATION")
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
}
