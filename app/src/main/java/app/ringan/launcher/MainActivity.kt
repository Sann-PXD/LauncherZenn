package app.ringan.launcher

import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Xml
import android.view.*
import android.view.animation.AccelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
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
        const val SRC_PANEL = 4
        const val SRC_LIST = 5
        const val SRC_PICKER = 6
        const val SRC_AZ = 7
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

    class Ref(val type: Int, val key: String, val src: Int, val item: Item? = null, val folder: Item? = null)

    class Drop(
        val kind: Int,
        val page: Int = 0,
        val target: Item? = null,
        val folder: Boolean = false,
        val dockIndex: Int = 0,
        val col: Int = 0,
        val row: Int = 0
    )

    class Aksi(val teks: String, val merah: Boolean, val fn: () -> Unit)
    class Tile(val emoji: String, val teks: String, val fn: () -> Unit)

    // Lencana centang dibuat hanya saat mode pilih aktif (hemat view)
    class SelReg(val key: String, val host: FrameLayout, val lp: FrameLayout.LayoutParams, val grup: Int) {
        var badge: View? = null
    }

    private val MP = ViewGroup.LayoutParams.MATCH_PARENT
    private val WC = ViewGroup.LayoutParams.WRAP_CONTENT
    private val quint = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val urutanKategori = listOf(
        "Sosial", "Game", "Musik", "Video", "Foto",
        "Produktivitas", "Berita", "Peta & Navigasi", "Lainnya"
    )
    private val daftarBentuk = arrayOf("Bawaan sistem", "Bulat", "Squircle", "Persegi membulat", "Kotak")
    private val namaEfek = arrayOf("Zoom dalam", "Kubus 3D", "Kipas", "Geser biasa")

    private lateinit var prefs: SharedPreferences
    private lateinit var awm: AppWidgetManager
    private lateinit var awHost: AppWidgetHost
    private lateinit var frame: FrameLayout
    private lateinit var overlay: FrameLayout
    private lateinit var root: FrameLayout
    private lateinit var pager: Pager
    private lateinit var content: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var pillWrap: FrameLayout
    private lateinit var dotsCap: FrameLayout
    private lateinit var dots: LinearLayout
    private lateinit var dock: FrameLayout
    private lateinit var dockPager: DockPager
    private lateinit var dockRow: LinearLayout
    private lateinit var dockDots: LinearLayout
    private lateinit var bstrip: View
    private lateinit var searchBox: EditText
    private lateinit var batalSearch: TextView
    private lateinit var libBox: LinearLayout
    private lateinit var libPage: PageView

    private val wm: WallpaperManager by lazy { WallpaperManager.getInstance(this) }

    private var tata = Tata()
    private var allApps: List<App> = emptyList()   // semua app, termasuk yang tersembunyi
    private var apps: List<App> = emptyList()       // hanya yang terlihat
    private val appMap = HashMap<String, App>()
    private val libCat = HashMap<String, String>()
    private val hidden = HashSet<String>()

    // Satu thread latar bersama (lebih hemat dari membuat Thread baru terus-menerus)
    private val io = Executors.newSingleThreadExecutor()

    private val bitmaps = HashMap<String, Bitmap>()
    private val fullKeys = HashSet<String>()
    private var infoMap: HashMap<String, LauncherActivityInfo> = HashMap()
    private var packCache: Pack? = null

    private val pageViews = ArrayList<PageView>()
    private val pageFilled = HashSet<Int>()
    private var animOld: HashMap<String, FloatArray>? = null
    private var libDirty = true

    private var hal = 0
    private var pageShift = 0
    private var topInset = 0
    private var navInset = 0
    private var frameX = 0
    private var frameY = 0
    private var lastW = 0
    private var lastH = 0
    private var retry = 0
    private var wpLast = 0L
    private val tmp = IntArray(2)
    private val tmp2 = IntArray(2)

    @Volatile
    private var generasi = 0
    private var paused = false
    private var firstResume = true

    private var cols = 4
    private var rows = 5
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

    private var dragging = false
    private var dragRef: Ref? = null
    private var ghost: View? = null
    private var ghostW = 0
    private var ghostH = 0
    private var dragSrcView: View? = null
    private var hoverView: View? = null
    private var edgeDir = 0
    private var rebuildTertunda = false
    private var suppressClick = false

    private var selMode = false
    private var selOrigin = SRC_HOME
    private val selKeys = LinkedHashSet<String>()
    private val selRegs = ArrayList<SelReg>()
    private var selBar: View? = null
    private var selCount: TextView? = null

    private var menuScrim: View? = null
    private var menuCard: View? = null
    private var menuAnchor: View? = null
    private var folderScrim: View? = null
    private var folderPanel: View? = null
    private var panelItem: Item? = null
    private var panelKeys: List<String> = emptyList()
    private var pgrid: FrameLayout? = null
    private var pscroll: ScrollView? = null
    private var prows = 3
    private var pcols = 4
    private var sheetBox: LinearLayout? = null
    private var sheetScrim: View? = null
    private var sheetHidden = false
    private var notifPanel: NotifPanel? = null
    private var ccPanel: ControlCenter? = null
    private var daftarPanel: FrameLayout? = null
    private var pinPad: PinPad? = null

    // Gestur dua jari geser ke bawah = daftar app A-Z
    private var twoY0 = 0f
    private var twoOn = false
    private var twoDone = false
    private var pullY0 = 0f
    private var pulling = false

    private var blurAnim: ValueAnimator? = null
    private var blurNow = 0f
    private var blurTo = 0f

    private val photoViews = HashMap<String, PhotoWidget>()
    private val photoBmps = HashMap<String, Bitmap>()
    private val photoIdx = HashMap<String, Int>()
    private val photoSz = HashMap<String, IntArray>()
    private var pickId = ""
    private var pendW: Item? = null
    private var pendPage = 0
    private var pendInfo: AppWidgetProviderInfo? = null

    private var rsItem: Item? = null
    private var rsPage = 0
    private var rsLayer: View? = null
    private var rsFrame: View? = null
    private val rsHandles = ArrayList<View>()
    private var rsC = 0
    private var rsR = 0
    private var rsSc = 1
    private var rsSr = 1
    private var rsHandle = -1

    private val refreshRun = Runnable { refresh() }
    private val wpRun = Runnable { wallpaperKirim(pager.scrollX) }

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
                if (tata.pages[lastHome].isEmpty()) return
                tambahHalamanLive()
                target = lastHome + 1
            }
            if (target < 0 || target > tata.pages.size - 1) return
            pager.go(target, 420L)
            frame.postDelayed(this, 850)
        }
    }

    private val photoRun = object : Runnable {
        override fun run() {
            if (!paused) {
                for (id in photoViews.keys.toList()) {
                    val n = fotoList(id).size
                    if (n > 1) {
                        photoIdx[id] = ((photoIdx[id] ?: 0) + 1) % n
                        muatFoto(id)
                    }
                }
            }
            frame.postDelayed(this, 7000)
        }
    }

    // ---------- Helper umum ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun bg(r: () -> Unit) {
        try {
            io.execute { r() }
        } catch (e: Exception) {
        }
    }

    private fun kolom() = prefs.getInt("cols", 4).coerceIn(3, 6)

    private fun baris() = prefs.getInt("rows", 5).coerceIn(4, 8)

    private fun iconTarget(): Int {
        val cw = (resources.displayMetrics.widthPixels - 2 * dp(8)) / kolom()
        return max(dp(32), cw * prefs.getInt("sizep", 68).coerceIn(40, 100) / 100 - dp(2))
    }

    private fun glass(style: Int, r: Int, rim: Float = 1.3f) = GlassDrawable(dp(r).toFloat(), style, dp(1) * rim)

    private fun tv(t: String, sp: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView {
        val x = TextView(this)
        x.text = t
        x.textSize = sp
        x.setTextColor(color)
        if (bold) x.typeface = Typeface.DEFAULT_BOLD
        return x
    }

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

    private fun bolehPull() = !dragging && !selMode && sheetBox == null && ccPanel == null && notifPanel == null && rsItem == null &&
        daftarPanel == null && pinPad == null

    // ---------- Siklus hidup ----------

    override fun attachBaseContext(newBase: Context) {
        val dm = newBase.resources.displayMetrics
        val skala = newBase.getSharedPreferences("cfg", MODE_PRIVATE).getInt("skala", 100).coerceIn(70, 140)
        val cfg = Configuration(newBase.resources.configuration)
        cfg.densityDpi = max(120, (min(dm.widthPixels, dm.heightPixels) / 360f * 160f * skala / 100f).roundToInt())
        cfg.fontScale = 1f
        applyOverrideConfiguration(cfg)
        super.attachBaseContext(newBase)
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cfg", MODE_PRIVATE)
        awm = AppWidgetManager.getInstance(this)
        awHost = AppWidgetHost(this, 0x4C5A)
        val saved = prefs.getString("tata", null)
        if (saved != null) {
            val t = Tata.fromJson(saved)
            if (t != null) tata = t
        }
        // Migrasi sekali: posisi isi folder kini mengikuti kolom ukuran folder
        if (!prefs.getBoolean("fpv2", false)) {
            for (pg in tata.pages) {
                for (x in pg) {
                    if (x.type == Item.FOLDER) x.compactFp()
                }
            }
            prefs.edit().putBoolean("fpv2", true).apply()
        }
        muatLibCat()
        muatHidden()

        pager = Pager(this)
        pager.style = prefs.getInt("efek", 0)
        pager.onPage = { p ->
            hal = p
            if (p != tata.pages.size) tutupKeyboard()
            if (!dragging) {
                for (q in pageViews.indices) {
                    if (abs(q - p) > 2) kosongkanHalaman(q)
                }
            }
        }
        pager.onScroll = { x ->
            animBawah(x)
            wallpaperGeser(x)
            jagaHalaman(x)
        }
        pager.onLong = { if (rsItem == null) sheetUtama() }
        pager.onSwipeDown = { if (bolehPull()) bukaCC() }
        pager.onSwipeUp = { if (bolehPull()) bukaNotif() }
        content = LinearLayout(this)
        content.orientation = LinearLayout.HORIZONTAL
        pager.addView(content, FrameLayout.LayoutParams(WC, MP))

        searchBox = EditText(this)
        searchBox.hint = "Cari app"
        searchBox.setHintTextColor(0x99FFFFFF.toInt())
        searchBox.setTextColor(Color.WHITE)
        searchBox.textSize = 15f
        searchBox.setSingleLine(true)
        searchBox.imeOptions = EditorInfo.IME_ACTION_SEARCH
        searchBox.background = glass(GlassDrawable.LIGHT, 16)
        searchBox.setPadding(dp(16), dp(11), dp(16), dp(11))
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                isiLibrary()
            }
        })
        searchBox.setOnFocusChangeListener { _, _ -> isiLibrary() }
        searchBox.setOnEditorActionListener { _, _, _ ->
            val q = searchBox.text.toString().trim().lowercase()
            val first = if (q.isEmpty()) null else apps.firstOrNull { it.label.lowercase().contains(q) }
            if (first != null) buka(first, null)
            true
        }
        batalSearch = tv("Batal", 14f)
        batalSearch.setPadding(dp(12), dp(8), dp(4), dp(8))
        batalSearch.visibility = View.GONE
        batalSearch.setOnClickListener {
            searchBox.setText("")
            tutupKeyboard()
            isiLibrary()
        }
        val searchRow = LinearLayout(this)
        searchRow.gravity = Gravity.CENTER_VERTICAL
        searchRow.addView(searchBox, LinearLayout.LayoutParams(0, WC, 1f))
        searchRow.addView(batalSearch, LinearLayout.LayoutParams(WC, WC))
        libBox = LinearLayout(this)
        libBox.orientation = LinearLayout.VERTICAL
        libBox.setPadding(0, dp(16), 0, 0)
        val libRoot = LinearLayout(this)
        libRoot.orientation = LinearLayout.VERTICAL
        libRoot.setPadding(dp(12), dp(14), dp(12), dp(28))
        libRoot.addView(searchRow, LinearLayout.LayoutParams(MP, WC))
        libRoot.addView(libBox, LinearLayout.LayoutParams(MP, WC))
        val sv = ScrollView(this)
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.isVerticalScrollBarEnabled = false
        sv.addView(libRoot)
        libPage = PageView(this)
        libPage.setBackgroundColor(0x55000000)
        libPage.addView(sv, FrameLayout.LayoutParams(MP, MP))

        val pill = LinearLayout(this)
        pill.gravity = Gravity.CENTER
        pill.setPadding(dp(16), 0, dp(18), 0)
        pill.background = glass(GlassDrawable.LIGHT, 17)
        pill.addView(SearchIconView(this), LinearLayout.LayoutParams(dp(15), dp(15)))
        val pt = tv("Cari", 13.5f)
        pt.setPadding(dp(7), 0, 0, 0)
        pill.addView(pt)
        pill.setOnClickListener { keLibrary(true) }
        pillWrap = FrameLayout(this)
        pillWrap.addView(pill, FrameLayout.LayoutParams(WC, dp(34), Gravity.CENTER))
        dots = LinearLayout(this)
        dots.gravity = Gravity.CENTER
        dots.setPadding(dp(10), 0, dp(10), 0)
        dotsCap = FrameLayout(this)
        dotsCap.background = glass(GlassDrawable.LIGHT, 12)
        dotsCap.addView(dots, FrameLayout.LayoutParams(WC, MP))

        dockRow = LinearLayout(this)
        dockRow.orientation = LinearLayout.HORIZONTAL
        dockPager = DockPager(this)
        dockPager.addView(dockRow, FrameLayout.LayoutParams(WC, MP))
        dockPager.onPage = { p -> updDockDots(p) }
        dockDots = LinearLayout(this)
        dockDots.gravity = Gravity.CENTER
        dock = FrameLayout(this)
        dock.background = glass(GlassDrawable.DARK, 30)
        dock.addView(dockPager, FrameLayout.LayoutParams(MP, MP))
        dock.addView(dockDots, FrameLayout.LayoutParams(MP, dp(8), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        bottomBar = LinearLayout(this)
        bottomBar.orientation = LinearLayout.VERTICAL
        bottomBar.gravity = Gravity.CENTER_HORIZONTAL
        bottomBar.addView(pillWrap, LinearLayout.LayoutParams(MP, dp(34)))
        val lpD = LinearLayout.LayoutParams(WC, dp(24))
        lpD.topMargin = dp(4)
        lpD.bottomMargin = dp(4)
        bottomBar.addView(dotsCap, lpD)
        bottomBar.addView(dock, LinearLayout.LayoutParams(MP, dp(80)))

        root = FrameLayout(this)
        root.addView(pager, FrameLayout.LayoutParams(MP, MP))
        root.addView(bottomBar, FrameLayout.LayoutParams(MP, WC, Gravity.BOTTOM))

        val strip = View(this)
        strip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pullY0 = e.rawY
                    pulling = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - pullY0
                    if (!pulling && dy > dp(10) && bolehPull()) {
                        pulling = true
                        siapCC()
                    }
                    val p = ccPanel
                    if (pulling && p != null) {
                        val q = (dy / dp(170)).coerceIn(0f, 1f)
                        p.alpha = q
                        p.scaleX = 0.94f + 0.06f * q
                        p.scaleY = p.scaleX
                        p.translationY = -(1f - q) * dp(30)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val p = ccPanel
                    if (pulling && p != null) {
                        if (p.alpha > 0.45f) bukaCC() else tutupCC(true)
                    }
                    pulling = false
                }
            }
            true
        }
        bstrip = View(this)
        bstrip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pullY0 = e.rawY
                    pulling = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = pullY0 - e.rawY
                    if (!pulling && dy > dp(10) && bolehPull()) {
                        pulling = true
                        siapNotif()
                    }
                    val p = notifPanel
                    if (pulling && p != null) p.translationY = max(0f, frame.height - dy * 1.15f)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val p = notifPanel
                    if (pulling && p != null) {
                        if (p.translationY < frame.height * 0.75f) bukaNotif() else tutupNotif(true)
                    }
                    pulling = false
                }
            }
            true
        }

        overlay = FrameLayout(this)
        frame = FrameLayout(this)
        frame.addView(root, FrameLayout.LayoutParams(MP, MP))
        frame.addView(strip, FrameLayout.LayoutParams(MP, dp(26)))
        frame.addView(bstrip, FrameLayout.LayoutParams(MP, dp(26), Gravity.BOTTOM))
        frame.addView(overlay, FrameLayout.LayoutParams(MP, MP))
        frame.setOnApplyWindowInsetsListener { _, ins ->
            topInset = ins.systemWindowInsetTop
            navInset = ins.systemWindowInsetBottom
            root.setPadding(0, topInset + dp(8), 0, navInset + dp(8))
            val lp = strip.layoutParams as FrameLayout.LayoutParams
            lp.topMargin = topInset
            strip.layoutParams = lp
            val lb = bstrip.layoutParams as FrameLayout.LayoutParams
            lb.bottomMargin = navInset
            bstrip.layoutParams = lb
            ins
        }
        setContentView(frame)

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
        // Pengaman: kalau layar masih kosong setelah beberapa detik, muat ulang
        frame.postDelayed({ pulihkan() }, 2500)

        if (!prefs.getBoolean("asked", false) && !isDefault()) {
            prefs.edit().putBoolean("asked", true).apply()
            frame.post { jadikanDefault() }
        }
    }

    override fun onStart() {
        super.onStart()
        try {
            awHost.startListening()
        } catch (e: Exception) {
        }
    }

    override fun onStop() {
        try {
            awHost.stopListening()
        } catch (e: Exception) {
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        paused = false
        frame.removeCallbacks(photoRun)
        frame.postDelayed(photoRun, 7000)
        if (!firstResume) zoomMasuk()
        firstResume = false
        pulihkan()
        for (id in photoViews.keys.toList()) {
            if (photoBmps[id] == null) muatFoto(id)
        }
        if (pager.pageW > 0) jagaHalaman(pager.scrollX)
        ccPanel?.refreshStates()
    }

    override fun onPause() {
        paused = true
        frame.removeCallbacks(photoRun)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::root.isInitialized) {
            // Jaga-jaga: tampilan tidak boleh tertinggal transparan
            frame.postDelayed({ if (!paused && root.alpha < 0.99f) pulihHome() }, 700)
        }
    }

    // Hemat RAM: saat launcher tidak terlihat, buang foto widget, isi library, dan halaman jauh
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && !dragging) {
            photoBmps.clear()
            for (pv in photoViews.values) pv.lepas()
            libBox.removeAllViews()
            bersihReg(1)
            libDirty = true
            for (q in pageViews.indices) {
                if (abs(q - hal) > 1) kosongkanHalaman(q)
            }
        }
    }

    override fun onDestroy() {
        getSystemService(LauncherApps::class.java).unregisterCallback(cb)
        NotifService.onChange = null
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        tutupMenu()
        tutupFolder(false)
        tutupSheet(false)
        tutupNotif(false)
        tutupCC(false)
        tutupDaftar(false)
        pinPad?.let { overlay.removeView(it) }
        pinPad = null
        selesaiResize()
        tutupKeyboard()
        if (selMode) keluarPilih()
        pager.go(0)
    }

    override fun onBackPressed() {
        if (pinPad != null) {
            pinPad?.let { overlay.removeView(it) }
            pinPad = null
        } else if (menuCard != null) {
            tutupMenu()
        } else if (daftarPanel != null) {
            tutupDaftar(true)
        } else if (ccPanel != null) {
            tutupCC(true)
        } else if (rsItem != null) {
            selesaiResize()
        } else if (notifPanel != null) {
            tutupNotif(true)
        } else if (selMode) {
            keluarPilih()
        } else if (folderPanel != null) {
            tutupFolder(true)
        } else if (sheetBox != null) {
            tutupSheet(true)
        } else if (pager.halaman() != 0) {
            pager.go(0)
        }
    }

    // Dua jari geser dari atas ke bawah di mana saja = daftar semua app A-Z
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (twoDone) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                twoDone = false
                twoOn = false
            }
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (ev.pointerCount == 2) {
                    twoY0 = (ev.getY(0) + ev.getY(1)) / 2f
                    twoOn = true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (twoOn && ev.pointerCount == 2) {
                    val y = (ev.getY(0) + ev.getY(1)) / 2f
                    if (y - twoY0 > dp(90) && bolehPull()) {
                        twoDone = true
                        val c = MotionEvent.obtain(ev)
                        c.action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(c)
                        c.recycle()
                        bukaDaftar()
                        return true
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (ev.pointerCount <= 2) twoOn = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> twoOn = false
        }
        return super.dispatchTouchEvent(ev)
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
            if (list.isEmpty() || pickId.isEmpty()) return
            for (u in list) {
                try {
                    contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (e: Exception) {
                }
            }
            prefs.edit().putString("fotos_$pickId", list.joinToString("|")).apply()
            photoIdx[pickId] = 0
            photoBmps.remove(pickId)
            muatFoto(pickId)
        } else if (requestCode == 3) {
            if (resultCode == RESULT_OK) konfigAw() else batalAw()
        } else if (requestCode == 4) {
            if (resultCode == RESULT_OK) selesaiAw() else batalAw()
        }
    }

    // Layar kosong? Muat ulang daftar app / bangun ulang tampilan
    private fun pulihkan() {
        if (!::pager.isInitialized) return
        if (apps.isEmpty()) {
            refresh()
        } else if (pager.width > 0 && (pageViews.isEmpty() || content.childCount < 2)) {
            rebuild()
        }
    }

    // ---------- Animasi ----------

    private fun zoomMasuk() {
        root.animate().cancel()
        root.scaleX = 1.12f
        root.scaleY = 1.12f
        root.alpha = 0f
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(380).setInterpolator(quint)
            .withEndAction {
                root.alpha = 1f
                root.scaleX = 1f
                root.scaleY = 1f
            }.start()
    }

    private fun animKeluar() {
        root.animate().cancel()
        root.animate().scaleX(1.12f).scaleY(1.12f).alpha(0f).setDuration(280)
            .setInterpolator(AccelerateInterpolator(1.2f)).start()
        root.postDelayed({ if (!paused) pulihHome() }, 1200)
    }

    private fun pulihHome() {
        root.animate().cancel()
        root.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start()
    }

    private fun blur(on: Boolean) {
        if (Build.VERSION.SDK_INT < 31) return
        val to = if (on) 24f else 0f
        if (to == blurTo) return
        blurTo = to
        blurAnim?.cancel()
        val a = ValueAnimator.ofFloat(blurNow, to)
        a.duration = 300
        a.interpolator = quint
        a.addUpdateListener {
            blurNow = it.animatedValue as Float
            try {
                if (blurNow < 0.5f) {
                    root.setRenderEffect(null)
                } else {
                    root.setRenderEffect(RenderEffect.createBlurEffect(blurNow, blurNow, Shader.TileMode.CLAMP))
                }
            } catch (e: Exception) {
            }
            try {
                window.setBackgroundBlurRadius((blurNow * 1.6f).toInt())
            } catch (e: Exception) {
            }
        }
        a.start()
        blurAnim = a
    }

    private fun cekBlur() {
        val popup = sheetBox != null && !sheetHidden
        val lain = folderPanel != null || notifPanel != null
        blur(popup || ccPanel != null || daftarPanel != null || (lain && prefs.getBoolean("blur", false)))
    }

    // Wallpaper dikirim paling sering tiap ~70ms (bukan tiap frame) supaya geser halaman ringan
    private fun wallpaperGeser(sx: Int) {
        if (!prefs.getBoolean("paralaks", true)) return
        val now = SystemClock.uptimeMillis()
        frame.removeCallbacks(wpRun)
        if (now - wpLast >= 70) {
            wpLast = now
            wallpaperKirim(sx)
        } else {
            frame.postDelayed(wpRun, 80)
        }
    }

    private fun wallpaperKirim(sx: Int) {
        val n = tata.pages.size
        val w = pager.pageW
        if (w <= 0 || n < 1) return
        val f = (sx.toFloat() / (w * n).toFloat()).coerceIn(0f, 1f)
        try {
            wm.setWallpaperOffsets(frame.windowToken, f, 0.5f)
        } catch (e: Exception) {
        }
    }

    private fun animBawah(x: Int) {
        val w = pager.pageW
        if (w <= 0) return
        val n = tata.pages.size
        val p = ((x - (n - 1) * w).toFloat() / w).coerceIn(0f, 1f)
        val f0 = (1f - x.toFloat() / w).coerceIn(0f, 1f)
        dock.alpha = 1f - p
        dock.translationY = p * (dockIcon + dp(60))
        dock.visibility = if (p >= 1f) View.INVISIBLE else View.VISIBLE
        dotsCap.alpha = 1f - p
        dotsCap.translationY = p * dp(40)
        dotsCap.visibility = if (dots.childCount < 2) View.GONE else if (p >= 1f) View.INVISIBLE else View.VISIBLE
        pillWrap.alpha = f0 * (1f - p)
        pillWrap.visibility = if (pillWrap.alpha <= 0.01f) View.INVISIBLE else View.VISIBLE
        val pos = x.toFloat() / w
        for (i in 0 until dots.childCount) {
            val cl = max(0f, 1f - abs(pos - i))
            val v = dots.getChildAt(i)
            v.alpha = 0.38f + 0.62f * cl
            v.scaleX = 1f + 0.35f * cl
            v.scaleY = v.scaleX
        }
    }

    // ---------- Halaman dimuat sesuai kebutuhan (hemat RAM) ----------

    private fun jagaHalaman(x: Int) {
        val w = pager.pageW
        if (w <= 0) return
        val f = x.toFloat() / w
        val a = floor(f).toInt()
        val b = ceil(f).toInt()
        for (p in a - 1..b + 1) isiHalaman(p)
        if (libDirty && b >= tata.pages.size - 1) isiLibrary()
    }

    private fun isiHalaman(p: Int) {
        if (p < 0 || p >= pageViews.size || !pageFilled.add(p)) return
        val page = pageViews[p]
        val old = animOld
        for (s in pageSlots[p] ?: emptyList()) {
            // Satu item rusak tidak boleh mengosongkan seluruh halaman
            val v = try {
                buatItem(s)
            } catch (e: Exception) {
                View(this)
            }
            val besar = s.item.type == Item.WIDGET || (s.item.type == Item.FOLDER && (s.spanC > 1 || s.spanR > 1))
            val inset = if (besar) dp(4) else 0
            val left = gridPadX + s.col * cellW
            val top = gridPadY + s.row * cellH
            val lp = FrameLayout.LayoutParams(s.spanC * cellW - 2 * inset, s.spanR * cellH - 2 * inset)
            lp.leftMargin = left + inset
            lp.topMargin = top + inset
            page.addView(v, lp)
            cellViews[s.item.id] = v
            if (old != null) {
                val o = old[s.item.id]
                if (o != null) {
                    if (o[0] == p.toFloat() && (o[1] != left.toFloat() || o[2] != top.toFloat())) {
                        v.translationX = o[1] - left
                        v.translationY = o[2] - top
                        v.animate().translationX(0f).translationY(0f).setDuration(340).setInterpolator(quint).start()
                    }
                } else if (old.isNotEmpty()) {
                    v.scaleX = 0.5f
                    v.scaleY = 0.5f
                    v.alpha = 0f
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(380)
                        .setInterpolator(OvershootInterpolator(1.6f)).start()
                }
            }
        }
    }

    private fun kosongkanHalaman(p: Int) {
        if (p < 0 || p >= pageViews.size || !pageFilled.remove(p)) return
        for (s in pageSlots[p] ?: emptyList()) {
            cellViews.remove(s.item.id)
            photoViews.remove(s.item.id)
        }
        pageViews[p].removeAllViews()
        selRegs.removeAll { it.grup == 0 && !it.host.isAttachedToWindow }
    }

    // ---------- Data & ikon (kerja berat di thread latar) ----------

    private fun refresh() {
        val gen = ++generasi
        val px = iconTarget()
        val kecil = min(px, dp(42))
        val want = HashSet<String>(tata.placedKeys())
        val pk = prefs.getString("pack", "") ?: ""
        val dens = resources.displayMetrics.densityDpi
        bg {
            try {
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
                if (list.isEmpty()) {
                    // Sistem belum siap (misalnya baru dibuka kunci): coba lagi sebentar
                    runOnUiThread { ulangRefresh(gen) }
                    return@bg
                }
                list.sortBy { it.label.lowercase() }
                val pack = if (pk.isNotEmpty()) muatPack(pk) else null
                val bm = HashMap<String, Bitmap>()
                for (a in list) bm[a.key] = ikonBitmap(a, infos[a.key], pack, if (a.key in want) px else kecil, dens)
                runOnUiThread {
                    if (gen == generasi) {
                        retry = 0
                        selesaiRefresh(list, bm, infos, pack, want)
                    }
                }
            } catch (e: Throwable) {
                runOnUiThread { ulangRefresh(gen) }
            }
        }
    }

    private fun ulangRefresh(gen: Int) {
        if (gen == generasi && retry < 8) {
            retry++
            frame.postDelayed(refreshRun, 1500L * retry)
        }
    }

    private fun selesaiRefresh(
        list: List<App>, bm: Map<String, Bitmap>, infos: HashMap<String, LauncherActivityInfo>,
        pack: Pack?, want: Set<String>
    ) {
        allApps = list
        apps = list.filter { it.key !in hidden }
        appMap.clear()
        for (a in apps) appMap[a.key] = a
        bitmaps.clear()
        bitmaps.putAll(bm)
        infoMap = infos
        packCache = pack
        fullKeys.clear()
        for (k in want) {
            if (appMap.containsKey(k)) fullKeys.add(k)
        }
        if (apps.isNotEmpty()) rekonsiliasi(apps)
        rebuild()
    }

    private fun naikkanIkon() {
        if (appMap.isEmpty()) return
        val miss = tata.placedKeys().filter { it !in fullKeys && appMap.containsKey(it) }
        if (miss.isEmpty()) return
        fullKeys.addAll(miss)
        val aps = miss.mapNotNull { appMap[it] }
        val px = iconTarget()
        val dens = resources.displayMetrics.densityDpi
        val pack = packCache
        val infos = infoMap
        bg {
            try {
                val res = HashMap<String, Bitmap>()
                for (a in aps) res[a.key] = ikonBitmap(a, infos[a.key], pack, px, dens)
                runOnUiThread {
                    bitmaps.putAll(res)
                    rebuild()
                }
            } catch (e: Throwable) {
            }
        }
    }

    // Aplikasi hanya dihapus dari tata letak kalau benar-benar sudah tidak terpasang
    private fun terpasang(key: String): Boolean {
        if (key.contains("@")) return true
        val pkg = key.substringBefore("/")
        return try {
            @Suppress("DEPRECATION")
            packageManager.getApplicationInfo(pkg, 0)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun rekonsiliasi(list: List<App>) {
        val valid = HashSet<String>()
        for (a in list) valid.add(a.key)
        if (!prefs.contains("tata")) tata.dock = dockAwal(list).toMutableList()
        tata.padDock()
        for (i in tata.dock.indices) {
            val k = tata.dock[i]
            if (k.isNotEmpty() && (k in hidden || (k !in valid && !terpasang(k)))) tata.dock[i] = ""
        }
        for (pg in tata.pages) {
            val it2 = pg.iterator()
            while (it2.hasNext()) {
                val item = it2.next()
                if (item.type == Item.APP && (item.id in hidden || (item.id !in valid && !terpasang(item.id)))) {
                    it2.remove()
                } else if (item.type == Item.FOLDER) {
                    val ok = HashSet<String>(valid)
                    for (k in item.keys) {
                        if (k !in valid && k !in hidden && terpasang(k)) ok.add(k)
                    }
                    item.retain(ok)
                }
            }
        }
        tata.cleanFolders()
        if (tata.pages.isEmpty()) tata.pages.add(ArrayList())
        val placed = tata.placedKeys()
        for (a in list) {
            if (a.key !in placed && a.key !in tata.removed) {
                tata.pages[tata.pages.size - 1].add(Item(Item.APP, a.key))
            }
        }
        simpanTata()
    }

    private fun simpanTata(prune: Boolean = true) {
        tata.normalize(kolom(), baris())
        tata.padDock()
        if (prune) {
            val cur = pager.halaman()
            var i = 0
            while (i < tata.pages.size) {
                if (tata.pages[i].isEmpty() && tata.pages.size > 1) {
                    tata.pages.removeAt(i)
                    if (i < cur) pageShift++
                } else {
                    i++
                }
            }
        }
        prefs.edit().putString("tata", tata.toJson()).apply()
        naikkanIkon()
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

    // ---------- Kategori library buatan sendiri ----------


    // ---------- App tersembunyi + kode 4 angka ----------

    private fun muatHidden() {
        val s = prefs.getString("hidden", "") ?: ""
        for (k in s.split("|")) {
            if (k.isNotEmpty()) hidden.add(k)
        }
    }

    private fun simpanHidden() {
        prefs.edit().putString("hidden", hidden.joinToString("|")).apply()
    }

    private fun adaPin() = prefs.getString("pin_h", null) != null

    private fun hashPin(pin: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val b = md.digest((salt + pin).toByteArray())
        val sb = StringBuilder()
        for (x in b) sb.append(String.format("%02x", x))
        return sb.toString()
    }

    private fun simpanPin(pin: String) {
        val salt = System.nanoTime().toString() + packageName
        prefs.edit().putString("pin_s", salt).putString("pin_h", hashPin(pin, salt)).apply()
    }

    private fun cekPin(pin: String): Boolean =
        prefs.getString("pin_h", null) == hashPin(pin, prefs.getString("pin_s", "") ?: "")

    // Tampilkan papan kode. cek mengembalikan true kalau kode benar (papan ditutup)
    private fun mintaPin(judulPad: String, sub: String, cek: (String) -> Boolean) {
        pinPad?.let { overlay.removeView(it) }
        var ref: PinPad? = null
        val pad = PinPad(this, judulPad, sub, cek) {
            val r = ref
            if (r != null) {
                overlay.removeView(r)
                if (pinPad === r) pinPad = null
            }
        }
        ref = pad
        pinPad = pad
        overlay.addView(pad, FrameLayout.LayoutParams(MP, MP))
    }

    // Buat kode baru: masukkan dua kali
    private fun buatPin(judulPad: String, selesai: () -> Unit) {
        mintaPin(judulPad, "Masukkan 4 angka") { p1 ->
            mintaPin("Ulangi kode", "Masukkan lagi untuk memastikan") { p2 ->
                if (p2 == p1) {
                    simpanPin(p1)
                    selesai()
                    true
                } else {
                    toast("Kode tidak sama")
                    false
                }
            }
            true
        }
    }

    private fun sembunyikan(keys: List<String>) {
        val ks = keys.filter { appMap.containsKey(it) }
        if (ks.isEmpty()) return
        if (adaPin()) {
            sembunyikanLangsung(ks)
        } else {
            buatPin("Buat kode") { sembunyikanLangsung(ks) }
        }
    }

    private fun sembunyikanLangsung(ks: List<String>) {
        for (k in ks) {
            tata.removeKey(k)
            tata.removed.add(k)
            hidden.add(k)
        }
        tata.cleanFolders()
        simpanHidden()
        tutupFolder(false)
        tutupDaftar(false)
        terapkanHidden()
        toast("${ks.size} app disembunyikan. Buka lewat gembok di riwayat notifikasi")
    }

    private fun sembunyikanPilihan() {
        val ks = selKeys.toList()
        keluarPilih()
        sembunyikan(ks)
    }

    // Hitung ulang daftar app yang terlihat, lalu bangun ulang tampilan
    private fun terapkanHidden() {
        apps = allApps.filter { it.key !in hidden }
        appMap.clear()
        for (a in apps) appMap[a.key] = a
        rekonsiliasi(apps)
        libDirty = true
        rebuild()
    }

    private fun bukaKunci() {
        if (!adaPin() || hidden.isEmpty()) {
            toast("Belum ada app tersembunyi")
            return
        }
        mintaPin("Masukkan kode", "Untuk melihat app tersembunyi") { k ->
            if (cekPin(k)) {
                tutupNotif(true)
                frame.postDelayed({ bukaSheet(viewBrankas()) }, 320)
                true
            } else {
                false
            }
        }
    }

    private fun keluarkanApp(a: App) {
        hidden.remove(a.key)
        tata.removed.remove(a.key)
        simpanHidden()
        terapkanHidden()
        toast("${a.label} dikembalikan")
        bukaSheet(viewBrankas())
    }

    private fun viewBrankas(): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(judul("Aplikasi tersembunyi"))
        val daftar = allApps.filter { it.key in hidden }
        if (daftar.isEmpty()) {
            val t = tv("Belum ada app tersembunyi", 14f, Ui.w(170))
            t.setPadding(dp(4), dp(8), 0, dp(16))
            box.addView(t)
        }
        for (a in daftar) {
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            row.background = glass(GlassDrawable.CLEAR, 16)
            row.setPadding(dp(12), dp(8), dp(10), dp(8))
            val img = ImageView(this)
            img.setImageBitmap(bitmaps[a.key])
            row.addView(img, LinearLayout.LayoutParams(dp(40), dp(40)))
            val t = tv(a.label, 15f)
            t.maxLines = 1
            t.ellipsize = TextUtils.TruncateAt.END
            t.setPadding(dp(12), 0, dp(8), 0)
            row.addView(t, LinearLayout.LayoutParams(0, WC, 1f))
            val k = tv("Keluarkan", 12.5f, Color.WHITE, true)
            k.gravity = Gravity.CENTER
            k.setPadding(dp(14), 0, dp(14), 0)
            k.background = glass(GlassDrawable.LIGHT, 15)
            k.setOnClickListener { keluarkanApp(a) }
            row.addView(k, LinearLayout.LayoutParams(WC, dp(32)))
            row.setOnClickListener {
                tutupSheet(false)
                buka(a, null)
            }
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.bottomMargin = dp(8)
            box.addView(row, lp)
        }
        val aksi = LinearLayout(this)
        val ubah = tv("Ubah kode", 14f, Color.WHITE, true)
        ubah.gravity = Gravity.CENTER
        ubah.background = glass(GlassDrawable.LIGHT, 18)
        ubah.setOnClickListener { buatPin("Kode baru") { toast("Kode diubah") } }
        val lpa = LinearLayout.LayoutParams(0, dp(40), 1f)
        lpa.setMargins(dp(4), dp(8), dp(4), 0)
        aksi.addView(ubah, lpa)
        val tutup = tv("Tutup", 14f, Color.WHITE, true)
        tutup.gravity = Gravity.CENTER
        tutup.background = glass(GlassDrawable.LIGHT, 18)
        tutup.setOnClickListener { tutupSheet(true) }
        val lpb = LinearLayout.LayoutParams(0, dp(40), 1f)
        lpb.setMargins(dp(4), dp(8), dp(4), 0)
        aksi.addView(tutup, lpb)
        val sv = ScrollView(this)
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.addView(box)
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        val tinggi = min(dp(60) * max(1, daftar.size) + dp(70), resources.displayMetrics.heightPixels * 55 / 100)
        wrap.addView(sv, LinearLayout.LayoutParams(MP, tinggi))
        wrap.addView(aksi, LinearLayout.LayoutParams(MP, WC))
        return wrap
    }

    private fun ubahKodeDariPengaturan() {
        if (!adaPin()) {
            toast("Belum ada kode. Kode dibuat saat pertama kali menyembunyikan app")
            return
        }
        mintaPin("Kode lama", "Masukkan kode saat ini") { k ->
            if (cekPin(k)) {
                buatPin("Kode baru") { toast("Kode diubah") }
                true
            } else {
                false
            }
        }
    }

    // ---------- Daftar semua app A-Z (dua jari geser ke bawah) ----------

    private fun bukaDaftar() {
        if (daftarPanel != null) return
        tutupKeyboard()
        val p = FrameLayout(this)
        p.setBackgroundColor(Color.argb(228, 0, 0, 0))
        p.isClickable = true
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), topInset + dp(64), dp(44), navInset + dp(20))
        val anchors = LinkedHashMap<String, View>()
        var cur = ""
        var card: LinearLayout? = null
        for (a in apps) {
            val h = a.label.trim().take(1).uppercase()
            val hh = if (h.isNotEmpty() && h[0].isLetter()) h else "#"
            if (hh != cur) {
                cur = hh
                val hd = headerLib(hh)
                anchors[hh] = hd
                col.addView(hd)
                val c = LinearLayout(this)
                c.orientation = LinearLayout.VERTICAL
                c.background = glass(GlassDrawable.LIGHT, 18)
                col.addView(c, LinearLayout.LayoutParams(MP, WC))
                card = c
            }
            card!!.addView(rowApp(a, SRC_AZ), LinearLayout.LayoutParams(MP, dp(56)))
        }
        val sv = ScrollView(this)
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.isVerticalScrollBarEnabled = false
        sv.addView(col)
        p.addView(sv, FrameLayout.LayoutParams(MP, MP))
        val ttl = tv("Semua app", 22f, Color.WHITE, true)
        val lt = FrameLayout.LayoutParams(WC, WC, Gravity.TOP or Gravity.START)
        lt.leftMargin = dp(20)
        lt.topMargin = topInset + dp(18)
        p.addView(ttl, lt)
        val x = tv("✕", 15f, Color.WHITE, true)
        x.gravity = Gravity.CENTER
        x.background = glass(GlassDrawable.CC, 18)
        x.setOnClickListener { tutupDaftar(true) }
        val lx = FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.END)
        lx.rightMargin = dp(16)
        lx.topMargin = topInset + dp(14)
        p.addView(x, lx)

        // Indeks huruf di kanan: sentuh/geser untuk loncat
        val kunci = anchors.keys.toList()
        if (kunci.isNotEmpty()) {
            val idx = LinearLayout(this)
            idx.orientation = LinearLayout.VERTICAL
            for (k in kunci) {
                val t = tv(k, 10.5f, Ui.w(200), true)
                t.gravity = Gravity.CENTER
                idx.addView(t, LinearLayout.LayoutParams(MP, 0, 1f))
            }
            idx.setOnTouchListener { v, e ->
                val n = kunci.size
                val i = (e.y / max(1, v.height) * n).toInt().coerceIn(0, n - 1)
                val tgt = anchors[kunci[i]]
                if (tgt != null) sv.scrollTo(0, tgt.top)
                true
            }
            val hIdx = min(kunci.size * dp(19), frame.height * 3 / 4)
            val li = FrameLayout.LayoutParams(dp(26), hIdx, Gravity.END or Gravity.CENTER_VERTICAL)
            li.rightMargin = dp(8)
            p.addView(idx, li)
        }
        p.alpha = 0f
        p.translationY = -dp(60).toFloat()
        overlay.addView(p, FrameLayout.LayoutParams(MP, MP))
        daftarPanel = p
        cekBlur()
        p.animate().alpha(1f).translationY(0f).setDuration(380).setInterpolator(quint).start()
    }

    private fun tutupDaftar(anim: Boolean) {
        val p = daftarPanel ?: return
        daftarPanel = null
        bersihReg(3)
        cekBlur()
        if (!anim) {
            overlay.removeView(p)
            return
        }
        p.animate().alpha(0f).translationY(-dp(60).toFloat()).setDuration(280)
            .withEndAction { overlay.removeView(p) }.start()
    }

    private fun catOf(a: App): String = libCat[a.key] ?: a.cat

    private fun muatLibCat() {
        val s = prefs.getString("libcat", null) ?: return
        try {
            val o = JSONObject(s)
            for (k in o.keys()) libCat[k] = o.getString(k)
        } catch (e: Exception) {
        }
    }

    private fun simpanLibCat() {
        val o = JSONObject()
        for ((k, v) in libCat) o.put(k, v)
        prefs.edit().putString("libcat", o.toString()).apply()
    }

    private fun segarLib() {
        tutupFolder(false)
        isiLibrary()
    }

    private fun pindahKategori(a: App) {
        val semua = ArrayList<String>(urutanKategori)
        for (v in libCat.values) {
            if (v !in semua) semua.add(v)
        }
        val nama = ArrayList<String>(semua)
        nama.add("＋ Kategori baru…")
        nama.add("↺ Kembalikan otomatis")
        AlertDialog.Builder(this).setTitle("Pindah ke kategori").setItems(nama.toTypedArray()) { _, w ->
            if (w < semua.size) {
                libCat[a.key] = semua[w]
                simpanLibCat()
                segarLib()
            } else if (w == semua.size) {
                val et = EditText(this)
                et.hint = "Nama kategori"
                AlertDialog.Builder(this)
                    .setTitle("Kategori baru")
                    .setView(et)
                    .setPositiveButton("Buat") { _, _ ->
                        val n = et.text.toString().trim()
                        if (n.isNotEmpty()) {
                            libCat[a.key] = n
                            simpanLibCat()
                            segarLib()
                        }
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            } else {
                libCat.remove(a.key)
                simpanLibCat()
                segarLib()
            }
        }.show()
    }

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

    private fun bentuk(s: Int, sz: Float): Path {
        val p = Path()
        val r = RectF(0f, 0f, sz, sz)
        when (s) {
            1 -> p.addCircle(sz / 2f, sz / 2f, sz / 2f, Path.Direction.CW)
            2 -> p.addRoundRect(r, sz * 0.34f, sz * 0.34f, Path.Direction.CW)
            3 -> p.addRoundRect(r, sz * 0.2f, sz * 0.2f, Path.Direction.CW)
            else -> p.addRect(r, Path.Direction.CW)
        }
        return p
    }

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
        val dr: Drawable = d ?: try {
            info!!.getBadgedIcon(dens)
        } catch (e: Exception) {
            packageManager.defaultActivityIcon
        }
        val glass = prefs.getBoolean("glass", true)
        var shape = prefs.getInt("shape", 0)
        if (glass && shape == 0) shape = 2
        val ins = if (glass) px * 0.045f else 0f
        val sz = px - 2f * ins
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val path: Path? = if (shape != 0) bentuk(shape, sz) else null
        path?.offset(ins, ins)
        if (glass && path != null) {
            val sp = Paint(Paint.ANTI_ALIAS_FLAG)
            sp.color = Color.argb(120, 0, 0, 0)
            sp.maskFilter = BlurMaskFilter(px * 0.04f, BlurMaskFilter.Blur.NORMAL)
            cv.save()
            cv.translate(0f, px * 0.02f)
            cv.drawPath(path, sp)
            cv.restore()
        }
        cv.save()
        if (path != null) cv.clipPath(path)
        cv.translate(ins, ins)
        if (shape != 0 && Build.VERSION.SDK_INT >= 26 && dr is AdaptiveIconDrawable) {
            val full = (sz * 1.5f).toInt()
            val off = (full - sz) / 2f
            cv.translate(-off, -off)
            val bgd = dr.background
            val fgd = dr.foreground
            if (bgd != null) {
                bgd.setBounds(0, 0, full, full)
                bgd.draw(cv)
            }
            if (fgd != null) {
                fgd.setBounds(0, 0, full, full)
                fgd.draw(cv)
            }
        } else {
            dr.setBounds(0, 0, sz.toInt(), sz.toInt())
            dr.draw(cv)
        }
        cv.restore()
        if (glass && path != null) {
            val rim = Paint(Paint.ANTI_ALIAS_FLAG)
            rim.style = Paint.Style.STROKE
            rim.strokeWidth = px * 0.03f
            rim.shader = LinearGradient(
                ins, ins, ins + sz, ins + sz,
                intArrayOf(Ui.w(215), Ui.w(30), Ui.w(30), Ui.w(150)),
                floatArrayOf(0f, 0.4f, 0.6f, 1f), Shader.TileMode.CLAMP
            )
            cv.drawPath(path, rim)
            val hi = Paint(Paint.ANTI_ALIAS_FLAG)
            hi.shader = LinearGradient(0f, ins, 0f, ins + sz * 0.5f, Ui.w(60), Ui.w(0), Shader.TileMode.CLAMP)
            cv.save()
            cv.clipPath(path)
            cv.drawRect(ins, ins, ins + sz, ins + sz * 0.5f, hi)
            cv.restore()
        }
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
        tata.padDock()

        gridPadX = dp(8)
        gridPadY = dp(6)
        cellW = (w - 2 * gridPadX) / cols
        dockIcon = max(dp(32), min(iconTarget(), cellW - dp(6)))
        val bottomH = dp(102) + dockIcon
        cellH = (h - bottomH - 2 * gridPadY) / rows
        iconPx = max(dp(32), min(iconTarget(), cellH - (if (labelsOn) dp(26) else dp(6))))

        val oldW = pager.pageW
        val raw = if (oldW > 0) (pager.scrollX.toFloat() / oldW).roundToInt() else hal
        val keep = max(0, raw - pageShift)
        pageShift = 0
        val old = HashMap<String, FloatArray>(posNew)
        posNew.clear()
        cellViews.clear()
        pageSlots.clear()
        photoViews.clear()
        pageViews.clear()
        pageFilled.clear()
        bersihReg(0)
        animOld = old

        content.removeAllViews()
        for (p in 0 until tata.pages.size) {
            val page = PageView(this)
            pageViews.add(page)
            val slots = tata.slotsOf(tata.pages[p], cols, rows)
            pageSlots[p] = slots
            for (s in slots) {
                posNew[s.item.id] = floatArrayOf(
                    p.toFloat(), (gridPadX + s.col * cellW).toFloat(), (gridPadY + s.row * cellH).toFloat()
                )
            }
            content.addView(page, LinearLayout.LayoutParams(w, MP))
        }
        content.addView(libPage, LinearLayout.LayoutParams(w, MP))
        pager.pageW = w

        val slides = tata.dock.size / 4
        val dw = w - dp(28)
        dockRow.removeAllViews()
        val dlp = LinearLayout.LayoutParams(MP, dockIcon + dp(26))
        dlp.setMargins(dp(14), 0, dp(14), dp(10))
        dock.layoutParams = dlp
        for (s in 0 until slides) {
            val rowv = LinearLayout(this)
            rowv.gravity = Gravity.CENTER
            for (i in 0 until 4) {
                val key = tata.dock[s * 4 + i]
                val a = if (key.isEmpty()) null else appMap[key]
                val v: View = if (a != null) sel(a, dockIcon, false, SRC_DOCK, null) else View(this)
                rowv.addView(v, LinearLayout.LayoutParams(0, MP, 1f))
            }
            dockRow.addView(rowv, LinearLayout.LayoutParams(dw, MP))
        }
        dockPager.pageW = dw
        buatDockDots(slides)

        hal = max(0, min(keep, tata.pages.size))
        buatTitik(tata.pages.size + 1)
        for (p in max(0, hal - 1)..min(tata.pages.size - 1, hal + 1)) isiHalaman(p)
        animOld = null
        if (hal >= tata.pages.size - 1) {
            isiLibrary()
        } else {
            libBox.removeAllViews()
            bersihReg(1)
            libDirty = true
        }
        if (hal > 0) {
            pager.postDelayed({ pager.scrollTo(hal * w, 0) }, 60)
        } else {
            pager.scrollTo(0, 0)
        }
        try {
            wm.setWallpaperOffsetSteps(1f / tata.pages.size, 1f)
        } catch (e: Exception) {
        }
        pager.post {
            pager.efek()
            animBawah(pager.scrollX)
        }
        if (rsItem != null) rsPos()
    }

    private fun buatDockDots(n: Int) {
        dockDots.removeAllViews()
        if (n < 2) {
            dockDots.visibility = View.GONE
            return
        }
        dockDots.visibility = View.VISIBLE
        for (i in 0 until n) {
            val v = View(this)
            v.background = Ui.rounded(Color.WHITE, dp(2).toFloat())
            val lp = LinearLayout.LayoutParams(dp(4), dp(4))
            lp.setMargins(dp(2), 0, dp(2), 0)
            dockDots.addView(v, lp)
        }
        updDockDots(dockPager.halaman())
    }

    private fun updDockDots(p: Int) {
        for (i in 0 until dockDots.childCount) dockDots.getChildAt(i).alpha = if (i == p) 1f else 0.35f
    }

    private fun buatItem(s: Slot): View {
        val item = s.item
        if (item.type == Item.APP) {
            val a = appMap[item.id] ?: return View(this)
            return sel(a, iconPx, labelsOn, SRC_HOME, null)
        }
        if (item.type == Item.FOLDER) return buatFolder(s)
        return buatWidget(s)
    }

    // Tanpa bayangan teks (bayangan blur mahal digambar tiap frame)
    private fun label(t: String): TextView {
        val x = tv(t, 11f)
        x.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        x.maxLines = 1
        x.ellipsize = TextUtils.TruncateAt.END
        x.gravity = Gravity.CENTER
        x.setPadding(dp(2), 0, dp(2), 0)
        return x
    }

    private fun checkView(): TextView {
        val t = tv("✓", 12f, Color.WHITE, true)
        t.gravity = Gravity.CENTER
        t.background = Ui.rounded(0xFF0A84FF.toInt(), dp(11).toFloat())
        return t
    }

    private fun grupDari(src: Int): Int = when (src) {
        SRC_HOME, SRC_DOCK -> 0
        SRC_LIB, SRC_LIST -> 1
        SRC_AZ -> 3
        else -> 2
    }

    private fun bersihReg(g: Int) {
        selRegs.removeAll { it.grup == g }
    }

    private fun pasangBadge(r: SelReg) {
        var b = r.badge
        if (b == null) {
            b = checkView()
            r.host.addView(b, r.lp)
            r.badge = b
        }
        b.visibility = if (r.key in selKeys) View.VISIBLE else View.GONE
    }

    private fun lepasBadge(r: SelReg) {
        val b = r.badge
        if (b != null) r.host.removeView(b)
        r.badge = null
    }

    private fun pasangAksi(
        cell: View, a: App, anchor: View, badgeHost: FrameLayout,
        badgeLp: FrameLayout.LayoutParams, src: Int, folder: Item?
    ) {
        val reg = SelReg(a.key, badgeHost, badgeLp, grupDari(src))
        selRegs.add(reg)
        if (selMode) pasangBadge(reg)
        cell.setOnTouchListener(CellTouch(Ref(Item.APP, a.key, src, null, folder)))
        cell.setOnClickListener {
            if (suppressClick) {
                suppressClick = false
            } else if (selMode) {
                toggleSel(a.key)
            } else {
                buka(a, anchor)
            }
        }
    }

    // Sel app: 4 view saja (LinearLayout, FrameLayout, ImageView, label)
    private fun sel(a: App, px: Int, showLabel: Boolean, src: Int, folder: Item?): LinearLayout {
        val cell = LinearLayout(this)
        cell.orientation = LinearLayout.VERTICAL
        cell.gravity = Gravity.CENTER
        val wrap = FrameLayout(this)
        val img = ImageView(this)
        img.setImageBitmap(bitmaps[a.key])
        wrap.addView(img, FrameLayout.LayoutParams(MP, MP))
        cell.addView(wrap, LinearLayout.LayoutParams(px, px))
        if (showLabel) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(4)
            cell.addView(label(a.label), lp)
        }
        pasangAksi(cell, a, wrap, wrap, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END), src, folder)
        return cell
    }

    // Isi folder menurut posisinya: sama persis dengan susunan saat folder dibuka
    private fun folderCells(f: Item, gc: Int, gr: Int): List<Bitmap?> {
        val arr = arrayOfNulls<Bitmap>(gc * gr)
        for ((i, k) in f.keys.withIndex()) {
            val pos = f.fp.getOrNull(i) ?: continue
            if (pos in 0 until gc * gr) arr[pos] = bitmaps[k]
        }
        return arr.toList()
    }

    private fun buatFolder(s: Slot): View {
        val f = s.item
        val fs = FolderSizes.get(f.size)
        val besar = s.spanC > 1 || s.spanR > 1
        val gc = fs.gc
        val gr = fs.gr
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        val ic = FolderTileView(this, folderCells(f, gc, gr), gc, gr, if (besar) 1 else 0)
        if (besar) ic.background = glass(GlassDrawable.LIGHT, 24)
        val tw: Int
        val th: Int
        if (besar) {
            tw = s.spanC * cellW - dp(10)
            th = s.spanR * cellH - dp(10) - (if (labelsOn) dp(24) else 0)
        } else {
            tw = iconPx
            th = iconPx
        }
        v.addView(ic, LinearLayout.LayoutParams(tw, max(th, dp(30))))
        if (labelsOn) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(4)
            v.addView(label(f.name), lp)
        }
        val ct = CellTouch(Ref(Item.FOLDER, f.id, SRC_HOME, f, null))
        v.setOnTouchListener(ct)
        v.setOnClickListener {
            if (suppressClick) {
                suppressClick = false
            } else if (!selMode) {
                var idx = -1
                if (besar) idx = ic.hit(ct.lx - ic.left, ct.ly - ic.top)
                val ki = if (idx >= 0) f.fp.indexOf(idx) else -1
                val key = if (ki >= 0 && ki < f.keys.size) f.keys[ki] else null
                val a = if (key != null) appMap[key] else null
                if (a != null) buka(a, ic) else bukaPanel(f.name, f.keys, ic, f)
            }
        }
        return v
    }

    private fun buatTitik(n: Int) {
        dots.removeAllViews()
        for (i in 0 until n) {
            val v = View(this)
            v.background = Ui.rounded(Color.WHITE, dp(3).toFloat())
            val lp = LinearLayout.LayoutParams(dp(6), dp(6))
            lp.setMargins(dp(4), 0, dp(4), 0)
            dots.addView(v, lp)
        }
        animBawah(pager.scrollX)
    }

    // ---------- App Library gaya iPhone ----------

    private fun headerLib(t: String): TextView {
        val x = tv(t, 13f, 0xCCFFFFFF.toInt(), true)
        x.setPadding(dp(4), dp(12), 0, dp(6))
        return x
    }

    private fun isiLibrary() {
        if (pager.pageW <= 0 || iconPx <= 0) return
        libDirty = false
        bersihReg(1)
        libBox.removeAllViews()
        val q = searchBox.text.toString().trim().lowercase()
        val mode = searchBox.hasFocus() || q.isNotEmpty()
        batalSearch.visibility = if (mode) View.VISIBLE else View.GONE
        if (mode) isiDaftar(q) else isiKartu()
    }

    private fun isiKartu() {
        val grup = LinkedHashMap<String, MutableList<App>>()
        for (nm in urutanKategori) grup[nm] = ArrayList()
        for (a in apps) grup.getOrPut(catOf(a)) { ArrayList() }.add(a)
        val gap = dp(14)
        val cardW = (pager.pageW - dp(24) - gap) / 2
        var row: LinearLayout? = null
        var n = 0
        for (e in grup.entries) {
            if (e.value.isEmpty()) continue
            if (n % 2 == 0) {
                row = LinearLayout(this)
                libBox.addView(row, LinearLayout.LayoutParams(MP, WC))
            }
            val lp = LinearLayout.LayoutParams(cardW, WC)
            lp.rightMargin = if (n % 2 == 0) gap else 0
            lp.bottomMargin = dp(16)
            row!!.addView(kartuKategori(e.key, e.value, cardW), lp)
            n++
        }
    }

    private fun kartuKategori(nama: String, l: List<App>, cardW: Int): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val pad = dp(10)
        val slot = (cardW - 3 * pad) / 2
        val ic = slot - dp(6)
        val prev = FrameLayout(this)
        prev.background = glass(GlassDrawable.LIGHT, 24)
        for (i in 0 until 4) {
            val lp = FrameLayout.LayoutParams(slot, slot)
            lp.leftMargin = pad + (i % 2) * (slot + pad)
            lp.topMargin = pad + (i / 2) * (slot + pad)
            if (i < 3 || l.size <= 4) {
                if (i < l.size) prev.addView(sel(l[i], ic, false, SRC_LIB, null), lp)
            } else {
                val bms = ArrayList<Bitmap?>()
                for (j in 3 until min(l.size, 7)) bms.add(bitmaps[l[j].key])
                prev.addView(FolderTileView(this, bms, 2, 2, 2), lp)
            }
        }
        prev.setOnClickListener {
            if (!selMode) bukaPanel(nama, l.map { it.key }, prev, null)
        }
        box.addView(prev, LinearLayout.LayoutParams(cardW, cardW))
        val t = tv(nama, 12f)
        t.gravity = Gravity.CENTER
        t.setPadding(0, dp(6), 0, 0)
        box.addView(t, LinearLayout.LayoutParams(MP, WC))
        return box
    }

    private fun isiDaftar(q: String) {
        val hasil = if (q.isEmpty()) apps else apps.filter { it.label.lowercase().contains(q) }
        if (hasil.isEmpty()) {
            libBox.addView(headerLib("Tidak ditemukan"))
            return
        }
        var cur = ""
        var card: LinearLayout? = null
        for (a in hasil) {
            val h = a.label.trim().take(1).uppercase()
            val hh = if (h.isNotEmpty() && h[0].isLetter()) h else "#"
            if (hh != cur) {
                cur = hh
                libBox.addView(headerLib(hh))
                val c = LinearLayout(this)
                c.orientation = LinearLayout.VERTICAL
                c.background = glass(GlassDrawable.LIGHT, 18)
                libBox.addView(c, LinearLayout.LayoutParams(MP, WC))
                card = c
            }
            card!!.addView(rowApp(a, SRC_LIST), LinearLayout.LayoutParams(MP, dp(56)))
        }
    }

    private fun rowApp(a: App, src: Int): View {
        val cell = FrameLayout(this)
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(14), 0, dp(14), 0)
        val img = ImageView(this)
        img.setImageBitmap(bitmaps[a.key])
        row.addView(img, LinearLayout.LayoutParams(dp(40), dp(40)))
        val t = tv(a.label, 16f)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        t.setPadding(dp(14), 0, dp(34), 0)
        row.addView(t, LinearLayout.LayoutParams(0, WC, 1f))
        cell.addView(row, FrameLayout.LayoutParams(MP, MP))
        val bl = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.END or Gravity.CENTER_VERTICAL)
        bl.rightMargin = dp(14)
        pasangAksi(cell, a, img, cell, bl, src, null)
        return cell
    }

    private fun keLibrary(fokus: Boolean) {
        pager.go(tata.pages.size, 460L)
        if (fokus) {
            pager.postDelayed({
                searchBox.requestFocus()
                getSystemService(InputMethodManager::class.java)
                    .showSoftInput(searchBox, InputMethodManager.SHOW_IMPLICIT)
            }, 460)
        }
    }

    private fun tutupKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(searchBox.windowToken, 0)
        searchBox.clearFocus()
    }

    // ---------- Sentuhan: tahan = menu, geser setelah tahan = pindahkan ----------

    inner class CellTouch(private val ref: Ref) : View.OnTouchListener {
        var lx = 0f
        var ly = 0f
        private var sx = 0f
        private var sy = 0f
        private var cx = 0f
        private var cy = 0f
        private var fired = false
        private var drag = false
        private var lp: Runnable? = null
        private val slop = ViewConfiguration.get(this@MainActivity).scaledTouchSlop
        private val kanDrag = ref.src == SRC_HOME || ref.src == SRC_DOCK || ref.src == SRC_LIB ||
            ref.src == SRC_PICKER || (ref.src == SRC_FOLDER && ref.folder != null)
        private val tekan = if (ref.type == Item.WIDGET) 0.97f else 0.92f

        private fun batal(v: View) {
            lp?.let { v.removeCallbacks(it) }
            lp = null
        }

        fun begin(v: View, rx: Float, ry: Float) {
            sx = rx
            sy = ry
            cx = rx
            cy = ry
            fired = true
            drag = false
            suppressClick = true
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            tampilMenu(v, ref)
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            cx = e.rawX
            cy = e.rawY
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX
                    sy = e.rawY
                    lx = e.x
                    ly = e.y
                    fired = false
                    drag = false
                    suppressClick = false
                    v.animate().cancel()
                    v.animate().scaleX(tekan).scaleY(tekan).setDuration(90).start()
                    if (!selMode) {
                        val r = Runnable {
                            fired = true
                            suppressClick = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            if (ref.src == SRC_PICKER) {
                                drag = true
                                mulaiDrag(v, ref, cx, cy)
                            } else {
                                val big = if (ref.type == Item.WIDGET) 1f else 1.1f
                                v.animate().scaleX(big).scaleY(big).setDuration(160).setInterpolator(quint).start()
                                tampilMenu(v, ref)
                            }
                        }
                        lp = r
                        v.postDelayed(r, 380)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val d = hypot(e.rawX - sx, e.rawY - sy)
                    if (!fired) {
                        if (d > slop) batal(v)
                    } else if (!drag) {
                        if (d > slop * 1.5f && kanDrag && !prefs.getBoolean("lock", false)) {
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
                    } else if (fired) {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(quint).start()
                    } else {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(280)
                            .setInterpolator(OvershootInterpolator(3f)).start()
                    }
                }
            }
            return false
        }
    }

    private fun namaWidget(k: String): String = when (k) {
        "clockbig" -> "Jam besar"
        "clock" -> "Jam"
        "battery" -> "Baterai"
        "photo1" -> "Foto lebar"
        "photo2" -> "Foto"
        else -> "Widget"
    }

    private fun spans(ref: Ref): IntArray {
        if (ref.src == SRC_PICKER) return spansKind(ref.key)
        val x = ref.item
        if (ref.type == Item.APP || x == null) return intArrayOf(1, 1)
        return intArrayOf(x.spanC(cols), x.spanR(rows))
    }

    private fun spansKind(k: String): IntArray {
        if (k == "clockbig") return intArrayOf(cols, 3)
        if (k == "photo1") return intArrayOf(cols, 2)
        if (k.startsWith("aw:")) return spansAw(awInfo(k.substring(3)))
        return intArrayOf(min(2, cols), 2)
    }

    private fun mulaiDrag(v: View, ref: Ref, rx: Float, ry: Float) {
        tutupMenu()
        ukurFrame()
        dragRef = ref
        dragging = true
        dragSrcView = v
        if (ref.src == SRC_PICKER) sembunyiSheet()
        val g: View
        if (ref.type == Item.WIDGET) {
            val sp = spans(ref)
            ghostW = (sp[0] * cellW * 0.7f).toInt()
            ghostH = (sp[1] * cellH * 0.7f).toInt()
            val f = FrameLayout(this)
            f.background = glass(GlassDrawable.CLEAR, 22, 2f)
            val t = tv(if (ref.src == SRC_PICKER && ref.key.startsWith("aw:")) "Widget" else namaWidget(ref.item?.kind ?: ref.key), 14f, Color.WHITE, true)
            t.gravity = Gravity.CENTER
            f.addView(t, FrameLayout.LayoutParams(MP, MP))
            g = f
        } else if (ref.type == Item.FOLDER) {
            ghostW = (iconPx * 1.15f).toInt()
            ghostH = ghostW
            val fs = FolderSizes.get(ref.item!!.size)
            g = FolderTileView(this, folderCells(ref.item, fs.gc, fs.gr), fs.gc, fs.gr, 0)
        } else {
            ghostW = (iconPx * 1.15f).toInt()
            ghostH = ghostW
            val iv = ImageView(this)
            iv.setImageBitmap(bitmaps[ref.key])
            g = iv
        }
        overlay.addView(g, FrameLayout.LayoutParams(ghostW, ghostH))
        ghost = g
        g.scaleX = 0.8f
        g.scaleY = 0.8f
        g.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(OvershootInterpolator(2f)).start()
        posGhost(rx, ry)
        v.animate().cancel()
        v.scaleX = 1f
        v.scaleY = 1f
        if (ref.src != SRC_PICKER) v.alpha = 0.25f
    }

    private fun posGhost(rx: Float, ry: Float) {
        val g = ghost ?: return
        g.x = rx - frameX - ghostW / 2f
        g.y = ry - frameY - ghostH / 2f
    }

    private fun geserDrag(rx: Float, ry: Float) {
        posGhost(rx, ry)
        val ref = dragRef
        if (ref != null && ref.src == SRC_FOLDER) return
        val fx = rx - frameX
        val dir = if (fx < dp(36)) -1 else if (fx > frame.width - dp(36)) 1 else 0
        if (dir != edgeDir) {
            frame.removeCallbacks(edgeRun)
            edgeDir = dir
            if (dir != 0) frame.postDelayed(edgeRun, 500)
        }
        val d = hitTest(rx, ry)
        var hv: View? = null
        if (d.kind == 1 && d.folder && d.target != null) hv = cellViews[d.target.id]
        if (hv !== hoverView) {
            hoverView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(140)?.start()
            hv?.animate()?.scaleX(1.15f)?.scaleY(1.15f)?.setDuration(140)?.start()
            if (hv != null) hv.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            hoverView = hv
        }
    }

    private fun selesaiDrag(rx: Float, ry: Float, batal: Boolean) {
        frame.removeCallbacks(edgeRun)
        edgeDir = 0
        hoverView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(100)?.start()
        hoverView = null
        val ref = dragRef
        val g = ghost
        ghost = null
        if (g != null) {
            g.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(180)
                .withEndAction { overlay.removeView(g) }.start()
        }
        dragSrcView?.alpha = 1f
        dragSrcView = null
        dragging = false
        dragRef = null
        if (ref != null && !batal) {
            if (ref.src == SRC_FOLDER) {
                dropPanel(ref, rx, ry)
            } else {
                dragRef = ref
                val d = hitTest(rx, ry)
                dragRef = null
                if (d.kind != 0) terapkanDrop(ref, d)
            }
        }
        if (sheetHidden) {
            sheetHidden = false
            val b = sheetBox
            sheetBox = null
            if (b != null) overlay.removeView(b)
            cekBlur()
        }
        if (rebuildTertunda) {
            rebuildTertunda = false
            rebuild()
        }
    }

    private fun hitTest(rx: Float, ry: Float): Drop {
        val ref = dragRef ?: return Drop(0)
        if (ref.type == Item.APP && dock.visibility == View.VISIBLE && dock.alpha > 0.5f) {
            val dl = IntArray(2)
            dock.getLocationOnScreen(dl)
            if (ry >= dl[1] - dp(10) && ry <= dl[1] + dock.height + dp(10) && rx >= dl[0] && rx <= dl[0] + dock.width) {
                val col = ((rx - dl[0]) / (dock.width / 4f)).toInt().coerceIn(0, 3)
                return Drop(2, dockIndex = dockPager.halaman() * 4 + col)
            }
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
        val sp = spans(ref)
        val sc = min(sp[0], cols)
        val sr = min(sp[1], rows)
        val items = tata.pages[p]
        val ign: Item? = if (ref.src == SRC_PICKER) {
            null
        } else if (ref.type == Item.APP) {
            items.firstOrNull { it.type == Item.APP && it.id == ref.key }
        } else {
            ref.item
        }
        val c: Int
        val r: Int
        if (sc == 1 && sr == 1) {
            c = floor((lx - gridPadX) / cellW).toInt().coerceIn(0, cols - 1)
            r = floor((ly - gridPadY) / cellH).toInt().coerceIn(0, rows - 1)
            val occ = items.firstOrNull { o ->
                o !== ign && o.col >= 0 && c >= o.col && c < o.col + o.spanC(cols) && r >= o.row && r < o.row + o.spanR(rows)
            }
            if (occ != null && ref.type == Item.APP && (occ.type == Item.APP || occ.type == Item.FOLDER)) {
                val fx = (lx - gridPadX - occ.col * cellW) / (occ.spanC(cols) * cellW).toFloat()
                val fy = (ly - gridPadY - occ.row * cellH) / (occ.spanR(rows) * cellH).toFloat()
                val sama = occ.type == Item.APP && occ.id == ref.key
                if (!sama && fx in 0.2f..0.8f && fy in 0.12f..0.82f) return Drop(1, p, occ, true, 0, c, r)
            }
        } else {
            c = Math.round((lx - gridPadX) / cellW - sc / 2f).coerceIn(0, cols - sc)
            r = Math.round((ly - gridPadY) / cellH - sr / 2f).coerceIn(0, rows - sr)
        }
        if (tata.free(items, cols, rows, c, r, sc, sr, ign)) return Drop(1, p, null, false, 0, c, r)
        val n = tata.nearest(items, cols, rows, c, r, sc, sr, ign) ?: return Drop(-1)
        return Drop(1, p, null, false, 0, n[0], n[1])
    }

    private fun terapkanDrop(ref: Ref, d: Drop) {
        if (d.kind == -1) {
            toast("Tidak cukup ruang di halaman ini")
            return
        }
        if (d.kind == 2) {
            if (ref.type != Item.APP) return
            tata.padDock()
            val di = d.dockIndex.coerceIn(0, tata.dock.size - 1)
            val old = tata.dock.indexOf(ref.key)
            if (old == di) return
            val occ = tata.dock[di]
            if (old >= 0) {
                tata.dock[old] = occ
                tata.dock[di] = ref.key
            } else {
                if (occ.isNotEmpty() && tata.dock.none { it.isEmpty() }) {
                    toast("Dock penuh. Tambah slide dock dulu")
                    return
                }
                tata.removeKey(ref.key)
                tata.removed.remove(ref.key)
                if (occ.isEmpty()) {
                    tata.dock[di] = ref.key
                } else {
                    var best = -1
                    var bd = Int.MAX_VALUE
                    for (i in tata.dock.indices) {
                        if (tata.dock[i].isEmpty() && abs(i - di) < bd) {
                            bd = abs(i - di)
                            best = i
                        }
                    }
                    tata.dock[best] = occ
                    tata.dock[di] = ref.key
                }
            }
        } else if (d.kind == 1) {
            val page = tata.pages[d.page]
            if (ref.src == SRC_PICKER) {
                val k = ref.key
                val w = Item(Item.WIDGET, "w" + System.currentTimeMillis())
                w.col = d.col
                w.row = d.row
                if (k.startsWith("aw:")) {
                    val info = awInfo(k.substring(3)) ?: return
                    val sp = spansAw(info)
                    w.kind = "aw"
                    w.sc = sp[0]
                    w.sr = sp[1]
                    mulaiBindAw(w, d.page, info)
                    return
                }
                w.kind = k
                if (k == "clockbig") {
                    w.sc = -1
                    w.sr = 3
                } else if (k == "photo1") {
                    w.sc = -1
                    w.sr = 2
                } else {
                    w.sc = 2
                    w.sr = 2
                }
                page.add(w)
            } else if (ref.type == Item.WIDGET || ref.type == Item.FOLDER) {
                val x = ref.item ?: return
                if (d.folder) return
                for (pg in tata.pages) pg.remove(x)
                x.col = d.col
                x.row = d.row
                page.add(x)
            } else {
                tata.removeKey(ref.key)
                tata.removed.remove(ref.key)
                val t = d.target
                if (d.folder && t != null && page.contains(t)) {
                    if (t.type == Item.FOLDER) {
                        t.addApp(ref.key)
                    } else {
                        val f = Item(Item.FOLDER, "f" + System.currentTimeMillis())
                        f.name = "Folder"
                        f.col = t.col
                        f.row = t.row
                        f.addApp(t.id)
                        f.addApp(ref.key)
                        page[page.indexOf(t)] = f
                    }
                } else {
                    val a = Item(Item.APP, ref.key)
                    a.col = d.col
                    a.row = d.row
                    page.add(a)
                }
            }
        } else {
            return
        }
        tata.cleanFolders()
        simpanTata()
        rebuild()
    }

    // Drop di dalam panel folder: susun bebas, tukar kalau terisi, atau keluar dari folder
    private fun dropPanel(ref: Ref, rx: Float, ry: Float) {
        val f = ref.folder ?: return
        val pn = folderPanel ?: return
        val g = pgrid ?: return
        pn.getLocationOnScreen(tmp)
        val inside = rx >= tmp[0] && rx <= tmp[0] + pn.width && ry >= tmp[1] && ry <= tmp[1] + pn.height
        if (!inside) {
            keluarkan(ref)
            return
        }
        g.getLocationOnScreen(tmp)
        val pcw = 4 * dp(70) / pcols
        val pch = dp(86)
        val c = floor((rx - tmp[0]) / pcw).toInt().coerceIn(0, pcols - 1)
        val r = floor((ry - tmp[1]) / pch).toInt().coerceIn(0, 7)
        val pos = r * pcols + c
        val i = f.keys.indexOf(ref.key)
        if (i < 0) return
        val j = f.fp.indexOf(pos)
        if (j >= 0 && j != i) f.fp[j] = f.fp[i]
        f.fp[i] = pos
        simpanTata()
        isiPanel()
        rebuild()
    }

    // ---------- Menu tahan (popup) ----------

    private fun tampilMenu(anchor: View, ref: Ref) {
        if (sheetBox != null || notifPanel != null || rsItem != null || ccPanel != null) return
        tutupMenu()
        val a: App? = if (ref.type == Item.APP) appMap[ref.key] else null
        val m = ArrayList<Aksi>()
        if (ref.type == Item.APP && a != null) {
            val lib = ref.src == SRC_LIB || ref.src == SRC_LIST || ref.src == SRC_PANEL || ref.src == SRC_AZ
            if (ref.src == SRC_HOME || ref.src == SRC_DOCK) {
                m.add(Aksi("Hapus dari layar utama", false) { hapusDariHome(ref.key) })
            }
            if (ref.src == SRC_FOLDER) {
                m.add(Aksi("Keluarkan dari folder", false) { keluarkan(ref) })
            }
            if (lib) {
                m.add(Aksi("Tambah ke layar utama", false) { tambahKeHome(ref.key) })
                m.add(Aksi("Pindah kategori", false) { pindahKategori(a) })
            }
            m.add(Aksi("Pilih beberapa", false) { mulaiPilih(if (lib) SRC_LIB else SRC_HOME, ref.key) })
            m.add(Aksi("Sembunyikan", false) { sembunyikan(listOf(ref.key)) })
            m.add(Aksi("Info app", false) { infoApp(a) })
            m.add(Aksi("Hapus app", true) { hapusApp(a) })
        } else if (ref.type == Item.FOLDER && ref.item != null) {
            val f = ref.item
            m.add(Aksi("Tambah aplikasi", false) { tambahKeFolder(f) })
            m.add(Aksi("Ubah nama", false) { ubahNama(f, null) })
            m.add(Aksi("Ukuran folder", false) { ukuranFolder(f) })
            m.add(Aksi("Bubarkan folder", true) { bubarkan(f) })
        } else if (ref.type == Item.WIDGET && ref.item != null) {
            val w = ref.item
            m.add(Aksi("Atur ukuran widget", false) { mulaiResize(w) })
            if (w.kind.startsWith("photo")) m.add(Aksi("Ganti foto", false) { pilihFoto(w.id) })
            m.add(Aksi("Hapus widget", true) { hapusWidget(w) })
        }
        if (m.isEmpty()) return

        val cw = dp(220)
        val rh = dp(48)
        val ch = rh * m.size
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.background = glass(GlassDrawable.DARK, 16)
        card.elevation = dp(10).toFloat()
        for ((i, ak) in m.withIndex()) {
            val t = tv(ak.teks, 15f, if (ak.merah) 0xFFFF453A.toInt() else Color.WHITE)
            t.gravity = Gravity.CENTER_VERTICAL
            t.setPadding(dp(18), 0, dp(18), 0)
            t.setOnClickListener {
                tutupMenu()
                ak.fn()
            }
            card.addView(t, LinearLayout.LayoutParams(MP, rh))
            if (i < m.size - 1) {
                val dv = View(this)
                dv.setBackgroundColor(Ui.w(34))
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
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260)
            .setInterpolator(OvershootInterpolator(1.1f)).start()
    }

    private fun tutupMenu() {
        menuScrim?.let { overlay.removeView(it) }
        menuCard?.let { overlay.removeView(it) }
        menuScrim = null
        menuCard = null
        menuAnchor?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(140)?.start()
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
        tutupFolder(false)
        tutupDaftar(false)
        simpanTata()
        rebuild()
        toast("Ditambahkan ke layar utama")
    }

    private fun keluarkan(ref: Ref) {
        val f = ref.folder ?: return
        val pi = tata.pageOf(f)
        tata.removeKey(ref.key)
        val page = if (pi >= 0) tata.pages[pi] else tata.pages[tata.pages.size - 1]
        page.add(Item(Item.APP, ref.key))
        tutupFolder(false)
        simpanTata()
        rebuild()
    }

    private fun bubarkan(f: Item) {
        val pi = tata.pageOf(f)
        if (pi < 0) return
        val page = tata.pages[pi]
        page.remove(f)
        for (key in f.keys) page.add(Item(Item.APP, key))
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

    private fun ukuranFolder(f: Item) {
        val opsi = FolderSizes.all.filter { it.sc <= kolom() && it.sr <= baris() }
        val nama = opsi.map { it.label }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Ukuran folder").setItems(nama) { _, w ->
            f.size = opsi[w].id
            f.compactFp()
            f.col = -1
            simpanTata()
            rebuild()
        }.show()
    }

    private fun tambahKeFolder(f: Item) {
        val kandidat = apps.filter { it.key !in f.keys }
        if (kandidat.isEmpty()) {
            toast("Semua app sudah ada di folder")
            return
        }
        val nama = kandidat.map { it.label }.toTypedArray()
        val cek = BooleanArray(kandidat.size)
        AlertDialog.Builder(this)
            .setTitle("Tambah ke ${f.name}")
            .setMultiChoiceItems(nama, cek) { _, i, on -> cek[i] = on }
            .setPositiveButton("Tambah") { _, _ ->
                for (i in kandidat.indices) {
                    if (cek[i]) {
                        tata.removeKey(kandidat[i].key)
                        tata.removed.remove(kandidat[i].key)
                        f.addApp(kandidat[i].key)
                    }
                }
                tata.cleanFolders()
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

    // ---------- Mode pilih banyak app ----------

    private fun mulaiPilih(origin: Int, key: String?) {
        tutupMenu()
        tutupSheet(true)
        selMode = true
        selOrigin = origin
        selKeys.clear()
        if (key != null) selKeys.add(key)
        for (r in selRegs) pasangBadge(r)
        tampilBar()
    }

    private fun toggleSel(key: String) {
        val on = if (selKeys.contains(key)) {
            selKeys.remove(key)
            false
        } else {
            selKeys.add(key)
            true
        }
        for (r in selRegs) {
            if (r.key != key) continue
            val b = r.badge ?: continue
            if (on) {
                b.visibility = View.VISIBLE
                b.scaleX = 0.3f
                b.scaleY = 0.3f
                b.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(3f)).start()
            } else {
                b.visibility = View.GONE
            }
        }
        selCount?.text = "${selKeys.size} dipilih"
    }

    private fun keluarPilih() {
        selMode = false
        selKeys.clear()
        for (r in selRegs) lepasBadge(r)
        val b = selBar
        selBar = null
        selCount = null
        if (b != null) {
            b.animate().translationY(b.height.toFloat() + dp(40)).alpha(0f).setDuration(240)
                .withEndAction { overlay.removeView(b) }.start()
        }
    }

    private fun tombolBar(teks: String, fn: () -> Unit): TextView {
        val t = tv(teks, 13f, Color.WHITE, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(12), 0, dp(12), 0)
        t.background = glass(GlassDrawable.LIGHT, 18)
        t.setOnClickListener { fn() }
        val lp = LinearLayout.LayoutParams(WC, dp(38))
        lp.leftMargin = dp(6)
        t.layoutParams = lp
        return t
    }

    private fun tampilBar() {
        if (selBar != null) return
        val bar = LinearLayout(this)
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.background = glass(GlassDrawable.DARK, 26)
        bar.setPadding(dp(16), dp(8), dp(8), dp(8))
        val cnt = tv("${selKeys.size} dipilih", 14f, Color.WHITE, true)
        selCount = cnt
        bar.addView(cnt, LinearLayout.LayoutParams(0, WC, 1f))
        bar.addView(tombolBar("📁 Folder") { buatFolderPilihan() })
        if (selOrigin == SRC_HOME) {
            bar.addView(tombolBar("Lepas") { lepasPilihan() })
        } else {
            bar.addView(tombolBar("＋ Layar") { tambahPilihan() })
        }
        bar.addView(tombolBar("Sembunyi") { sembunyikanPilihan() })
        bar.addView(tombolBar("✕") { keluarPilih() })
        val lp = FrameLayout.LayoutParams(MP, WC, Gravity.BOTTOM)
        lp.setMargins(dp(12), 0, dp(12), navInset + dp(14))
        overlay.addView(bar, lp)
        selBar = bar
        bar.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                bar.viewTreeObserver.removeOnPreDrawListener(this)
                bar.translationY = bar.height.toFloat() + dp(40)
                bar.animate().translationY(0f).setDuration(380).setInterpolator(quint).start()
                return true
            }
        })
    }

    private fun buatFolderPilihan() {
        val keys = ArrayList<String>()
        for (k in selKeys) {
            if (appMap.containsKey(k)) keys.add(k)
        }
        if (keys.size < 2) {
            toast("Pilih minimal 2 app")
            return
        }
        var pi = -1
        var fc = -1
        var fr = -1
        for (p in 0 until tata.pages.size) {
            for (x in tata.pages[p]) {
                if (pi < 0 && x.type == Item.APP && x.id in selKeys) {
                    pi = p
                    fc = x.col
                    fr = x.row
                }
            }
        }
        for (k in keys) {
            tata.removeKey(k)
            tata.removed.remove(k)
        }
        val f = Item(Item.FOLDER, "f" + System.currentTimeMillis())
        f.name = "Folder"
        for (k in keys) f.addApp(k)
        f.col = fc
        f.row = fr
        val page = if (pi >= 0 && pi < tata.pages.size) tata.pages[pi] else tata.pages[tata.pages.size - 1]
        page.add(f)
        tutupFolder(false)
        keluarPilih()
        simpanTata()
        rebuild()
        toast("Folder dibuat")
    }

    private fun lepasPilihan() {
        var n = 0
        for (k in selKeys) {
            tata.removeKey(k)
            tata.removed.add(k)
            n++
        }
        tutupFolder(false)
        keluarPilih()
        simpanTata()
        rebuild()
        toast("$n app dilepas dari layar utama")
    }

    private fun tambahPilihan() {
        val placed = tata.placedKeys()
        var n = 0
        for (k in selKeys) {
            if (k !in placed && appMap.containsKey(k)) {
                tata.removed.remove(k)
                tata.pages[tata.pages.size - 1].add(Item(Item.APP, k))
                n++
            }
        }
        tutupFolder(false)
        tutupDaftar(false)
        keluarPilih()
        simpanTata()
        rebuild()
        toast("$n app ditambahkan ke layar utama")
    }

    // ---------- Panel folder / kategori ----------

    private fun bukaPanel(judulPanel: String, keys: List<String>, anchor: View, f: Item?) {
        tutupFolder(false)
        f?.fixFp()
        panelItem = f
        panelKeys = ArrayList(keys)
        val sc = View(this)
        sc.setBackgroundColor(0x77000000)
        sc.alpha = 0f
        sc.setOnClickListener { tutupFolder(true) }
        overlay.addView(sc, FrameLayout.LayoutParams(MP, MP))
        folderScrim = sc
        sc.animate().alpha(1f).setDuration(240).start()

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = glass(GlassDrawable.DARK, 30)
        panel.setPadding(dp(14), dp(14), dp(14), dp(18))
        panel.isClickable = true
        val title = tv(judulPanel, 16f, Color.WHITE, true)
        title.gravity = Gravity.CENTER
        title.setPadding(0, 0, 0, dp(10))
        if (f != null) title.setOnClickListener { ubahNama(f, title) }
        panel.addView(title, LinearLayout.LayoutParams(MP, WC))

        val g = FrameLayout(this)
        pgrid = g
        val scroll = ScrollView(this)
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(g)
        pscroll = scroll
        panel.addView(scroll, LinearLayout.LayoutParams(4 * dp(70), WC))
        isiPanel()

        overlay.addView(panel, FrameLayout.LayoutParams(WC, WC, Gravity.CENTER))
        folderPanel = panel
        panel.alpha = 0f
        cekBlur()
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
                panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420).setInterpolator(quint).start()
                return true
            }
        })
    }

    // Grid panel memakai jumlah kolom yang sama dengan ikon pratinjau folder di layar utama
    private fun isiPanel() {
        val g = pgrid ?: return
        bersihReg(2)
        g.removeAllViews()
        val f = panelItem
        val keys: List<String> = if (f != null) f.keys else panelKeys
        val fs = if (f != null) FolderSizes.get(f.size) else null
        pcols = if (fs != null) fs.gc else 4
        val pcw = 4 * dp(70) / pcols
        val pch = dp(86)
        val ipx = min(dp(48), pcw - dp(10))
        val lab = pcw >= dp(60)
        var maxRow = 0
        for ((i, k) in keys.withIndex()) {
            val a = appMap[k] ?: continue
            val pos = if (f != null) f.fp[i] else i
            val c = pos % pcols
            val r = pos / pcols
            maxRow = max(maxRow, r)
            val lp = FrameLayout.LayoutParams(pcw, pch)
            lp.leftMargin = c * pcw
            lp.topMargin = r * pch
            g.addView(sel(a, ipx, lab, if (f != null) SRC_FOLDER else SRC_PANEL, f), lp)
        }
        prows = if (fs != null) min(8, max(max(3, fs.gr), maxRow + 2)) else max(1, maxRow + 1)
        g.layoutParams = FrameLayout.LayoutParams(pcw * pcols, prows * pch)
        val sv = pscroll
        if (sv != null) {
            val lp = sv.layoutParams
            lp.height = min(prows * pch, resources.displayMetrics.heightPixels * 52 / 100)
            sv.layoutParams = lp
        }
    }

    private fun tutupFolder(anim: Boolean) {
        val p = folderPanel
        val sc = folderScrim
        folderPanel = null
        folderScrim = null
        panelItem = null
        pgrid = null
        pscroll = null
        bersihReg(2)
        if (p == null && sc == null) return
        cekBlur()
        if (!anim) {
            if (p != null) overlay.removeView(p)
            if (sc != null) overlay.removeView(sc)
            return
        }
        sc?.animate()?.alpha(0f)?.setDuration(220)?.withEndAction { overlay.removeView(sc) }?.start()
        p?.animate()?.scaleX(0.2f)?.scaleY(0.2f)?.alpha(0f)?.setDuration(280)
            ?.setInterpolator(AccelerateInterpolator(1.4f))
            ?.withEndAction { overlay.removeView(p) }?.start()
    }

    // ---------- Popup liquid glass (tahan layar kosong) ----------

    private fun judul(t: String): TextView {
        val x = tv(t, 18f, Color.WHITE, true)
        x.setPadding(dp(4), 0, 0, dp(12))
        return x
    }

    private fun sheetUtama() {
        if (dragging || selMode || sheetBox != null || menuCard != null || folderPanel != null ||
            notifPanel != null || ccPanel != null
        ) return
        pager.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.addView(judul("LauncherZenn"))
        val kunci = prefs.getBoolean("lock", false)
        val t = listOf(
            Tile("➕", "Tambah sheet") {
                tutupSheet(true)
                tambahHalaman()
            },
            Tile("🧩", "Widget") {
                bukaSheet(viewPicker())
            },
            Tile("✅", "Pilih app") {
                mulaiPilih(SRC_HOME, null)
            },
            Tile("🔍", "Cari app") {
                tutupSheet(true)
                keLibrary(true)
            },
            Tile("🔔", "Notifikasi") {
                tutupSheet(true)
                frame.postDelayed({ bukaNotif() }, 280)
            },
            Tile("🎛️", "Pusat kontrol") {
                tutupSheet(true)
                frame.postDelayed({ bukaCC() }, 280)
            },
            Tile("🎨", "Icon pack") {
                tutupSheet(true)
                pilihPack()
            },
            Tile("🔷", "Bentuk ikon") {
                tutupSheet(true)
                pilihBentuk()
            },
            Tile(if (kunci) "🔓" else "🔒", if (kunci) "Buka kunci layout" else "Kunci layout") {
                prefs.edit().putBoolean("lock", !kunci).apply()
                tutupSheet(true)
                toast(if (kunci) "Layout dibuka" else "Layout dikunci")
            },
            Tile("🗂️", "Tambah slide dock") {
                tutupSheet(true)
                tambahSlideDock()
            },
            Tile("➖", "Hapus slide dock") {
                tutupSheet(true)
                hapusSlideDock()
            },
            Tile("⚙️", "Pengaturan") {
                bukaSheet(viewPengaturan())
            }
        )
        for (r in 0 until 4) {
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
        v.background = glass(GlassDrawable.CLEAR, 20, 1.4f)
        v.setPadding(dp(6), dp(8), dp(6), dp(8))
        val e = tv(t.emoji, 26f)
        e.gravity = Gravity.CENTER
        val l = tv(t.teks, 11.5f)
        l.gravity = Gravity.CENTER
        l.maxLines = 2
        v.addView(e, LinearLayout.LayoutParams(MP, WC))
        v.addView(l, LinearLayout.LayoutParams(MP, WC))
        v.setOnClickListener { t.fn() }
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(3f)).start()
            }
            false
        }
        val lp = LinearLayout.LayoutParams(0, dp(84), 1f)
        lp.setMargins(dp(4), dp(4), dp(4), dp(4))
        v.layoutParams = lp
        return v
    }

    private fun bukaSheet(content: View) {
        val lama = sheetBox
        if (lama != null) {
            lama.removeViewAt(0)
            content.alpha = 0f
            lama.addView(content)
            content.animate().alpha(1f).setDuration(240).start()
            return
        }
        val sc = View(this)
        sc.setBackgroundColor(0x44000000)
        sc.alpha = 0f
        sc.setOnClickListener { tutupSheet(true) }
        overlay.addView(sc, FrameLayout.LayoutParams(MP, MP))
        sheetScrim = sc
        sc.animate().alpha(1f).setDuration(300).start()

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.background = glass(GlassDrawable.DARK, 34, 1.6f)
        box.setPadding(dp(16), dp(16), dp(16), dp(16))
        box.isClickable = true
        box.addView(content)
        val lp = FrameLayout.LayoutParams(MP, WC, Gravity.BOTTOM)
        lp.setMargins(dp(14), 0, dp(14), navInset + dp(14))
        box.alpha = 0f
        overlay.addView(box, lp)
        sheetBox = box
        cekBlur()
        box.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                box.viewTreeObserver.removeOnPreDrawListener(this)
                box.pivotX = box.width / 2f
                box.pivotY = box.height.toFloat()
                box.scaleX = 0.9f
                box.scaleY = 0.9f
                box.translationY = dp(50).toFloat()
                box.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(480)
                    .setInterpolator(quint).start()
                return true
            }
        })
    }

    private fun sembunyiSheet() {
        val box = sheetBox ?: return
        sheetScrim?.let { overlay.removeView(it) }
        sheetScrim = null
        box.animate().alpha(0f).translationY(dp(40).toFloat()).setDuration(220).start()
        sheetHidden = true
        cekBlur()
    }

    private fun tutupSheet(anim: Boolean) {
        val box = sheetBox ?: return
        val sc = sheetScrim
        sheetBox = null
        sheetScrim = null
        sheetHidden = false
        cekBlur()
        if (!anim) {
            overlay.removeView(box)
            if (sc != null) overlay.removeView(sc)
            return
        }
        sc?.animate()?.alpha(0f)?.setDuration(260)?.withEndAction { overlay.removeView(sc) }?.start()
        box.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(dp(40).toFloat()).setDuration(280)
            .setInterpolator(AccelerateInterpolator(1.5f))
            .withEndAction { overlay.removeView(box) }.start()
    }

    // ---------- Pengaturan ----------

    private fun kartu(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = glass(GlassDrawable.CLEAR, 16)
        c.setPadding(dp(16), dp(12), dp(16), dp(12))
        val lp = LinearLayout.LayoutParams(MP, WC)
        lp.bottomMargin = dp(8)
        c.layoutParams = lp
        return c
    }

    private fun kartuSlider(judul: String, mn: Int, mx: Int, nilai: Int, simpan: (Int) -> Unit): View {
        val card = kartu()
        val bar = LinearLayout(this)
        val vt = tv(nilai.toString(), 14f, 0xCCFFFFFF.toInt())
        bar.addView(tv(judul, 14f), LinearLayout.LayoutParams(0, WC, 1f))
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
        row.gravity = Gravity.CENTER_VERTICAL
        val sw = Switch(this)
        sw.isChecked = nilai
        sw.setOnCheckedChangeListener { _, c -> simpan(c) }
        row.addView(tv(judul, 14f), LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(sw, LinearLayout.LayoutParams(WC, WC))
        card.addView(row)
        return card
    }

    private fun kartuTombol(judul: String, nilai: String, aksi: () -> Unit): View {
        val card = kartu()
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(tv(judul, 14f), LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(tv("$nilai  ›", 14f, 0xCCFFFFFF.toInt()), LinearLayout.LayoutParams(WC, WC))
        card.addView(row)
        card.setOnClickListener { aksi() }
        return card
    }

    private fun viewPengaturan(): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(judul("Pengaturan"))
        box.addView(kartuTombol("Efek pindah halaman", namaEfek[prefs.getInt("efek", 0).coerceIn(0, 3)]) {
            tutupSheet(true)
            pilihEfek()
        })
        box.addView(kartuSlider("Skala launcher (%) · kebal DPI sistem", 70, 140, prefs.getInt("skala", 100)) {
            prefs.edit().putInt("skala", it).apply()
            recreate()
        })
        box.addView(kartuSlider("Ukuran ikon (% dari sel)", 40, 100, prefs.getInt("sizep", 68).coerceIn(40, 100)) {
            prefs.edit().putInt("sizep", it).apply()
            refresh()
        })
        box.addView(kartuSlider("Jumlah kolom", 3, 6, kolom()) {
            prefs.edit().putInt("cols", it).apply()
            simpanTata()
            rebuild()
            refresh()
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
        box.addView(kartuSwitch("Tampilkan nama widget kecil", prefs.getBoolean("wlabels", false)) {
            prefs.edit().putBoolean("wlabels", it).apply()
            rebuild()
        })
        box.addView(kartuSwitch("Ubin Pusat Kontrol kotak membulat", prefs.getBoolean("ccsquare", false)) {
            prefs.edit().putBoolean("ccsquare", it).apply()
        })
        box.addView(kartuSwitch("Efek kaca pada ikon", prefs.getBoolean("glass", true)) {
            prefs.edit().putBoolean("glass", it).apply()
            refresh()
        })
        box.addView(kartuSwitch("Wallpaper ikut bergeser", prefs.getBoolean("paralaks", true)) {
            prefs.edit().putBoolean("paralaks", it).apply()
        })
        if (Build.VERSION.SDK_INT >= 31) {
            box.addView(kartuSwitch("Blur saat folder/notifikasi terbuka", prefs.getBoolean("blur", false)) {
                prefs.edit().putBoolean("blur", it).apply()
                cekBlur()
            })
        }
        box.addView(kartuSwitch("Kunci layout", prefs.getBoolean("lock", false)) {
            prefs.edit().putBoolean("lock", it).apply()
        })
        box.addView(kartuTombol("Bentuk ikon", daftarBentuk[prefs.getInt("shape", 0).coerceIn(0, 4)]) {
            tutupSheet(true)
            pilihBentuk()
        })
        box.addView(kartuTombol("Icon pack", namaPack()) {
            tutupSheet(true)
            pilihPack()
        })
        box.addView(kartuTombol("Kode app tersembunyi", if (adaPin()) "Ubah" else "Belum ada") {
            tutupSheet(true)
            ubahKodeDariPengaturan()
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

    private fun pilihEfek() {
        AlertDialog.Builder(this).setTitle("Efek pindah halaman").setItems(namaEfek) { _, w ->
            prefs.edit().putInt("efek", w).apply()
            pager.style = w
            pager.efek()
        }.show()
    }

    // ---------- Sheet / halaman / dock ----------

    private fun tambahHalaman() {
        tata.pages.add(ArrayList())
        simpanTata(false)
        rebuild()
        pager.postDelayed({ pager.go(tata.pages.size - 1, 460L) }, 120)
        toast("Sheet ditambahkan")
    }

    private fun tambahHalamanLive() {
        tata.pages.add(ArrayList())
        prefs.edit().putString("tata", tata.toJson()).apply()
        val pv = PageView(this)
        content.addView(pv, content.childCount - 1, LinearLayout.LayoutParams(pager.pageW, MP))
        pageViews.add(pv)
        pageFilled.add(pageViews.size - 1)
        pageSlots[tata.pages.size - 1] = emptyList()
        buatTitik(tata.pages.size + 1)
        pager.efek()
    }

    private fun tambahSlideDock() {
        tata.padDock()
        repeat(4) { tata.dock.add("") }
        simpanTata(false)
        rebuild()
        dockPager.postDelayed({ dockPager.go(tata.dock.size / 4 - 1) }, 150)
        toast("Slide dock ditambahkan. Geser dock ke kanan lalu taruh app")
    }

    private fun hapusSlideDock() {
        if (tata.dock.size > 4 && tata.dock.takeLast(4).all { it.isEmpty() }) {
            repeat(4) { tata.dock.removeAt(tata.dock.size - 1) }
            simpanTata(false)
            rebuild()
            toast("Slide dock dihapus")
        } else {
            toast("Slide dock terakhir masih berisi, atau hanya satu slide")
        }
    }

    // ---------- Widget ----------

    private fun viewWidget(kind: String, r: Int): View = when (kind) {
        "clockbig" -> ClockBigView(this)
        "clock" -> {
            val c = AnalogClockView(this)
            c.background = glass(GlassDrawable.CLEAR, r, 1.8f)
            c
        }
        "battery" -> {
            val c = BatteryView(this)
            c.background = glass(GlassDrawable.CLEAR, r, 1.8f)
            c
        }
        else -> PhotoWidget(this, dp(r).toFloat())
    }

    private fun pasangW(v: View, w: Item, klik: (() -> Unit)?) {
        v.setOnTouchListener(CellTouch(Ref(Item.WIDGET, w.id, SRC_HOME, w, null)))
        v.setOnClickListener {
            if (suppressClick) {
                suppressClick = false
            } else if (!selMode && klik != null) {
                klik()
            }
        }
    }

    private fun buatWidget(s: Slot): View {
        val w = s.item
        val wpx = s.spanC * cellW - dp(8)
        val hpx = s.spanR * cellH - dp(8)
        if (w.kind == "aw") return viewAw(w, wpx, hpx)
        val kecil = w.kind == "clock" || w.kind == "battery" || w.kind == "photo2"
        val lab = kecil && prefs.getBoolean("wlabels", false)
        var tw = wpx
        var th = hpx - (if (kecil) dp(26) else 0)
        if (kecil && s.spanC == s.spanR) {
            val side = min(wpx, th)
            tw = side
            th = side
        }
        val foto = w.kind.startsWith("photo")
        val klik: (() -> Unit)? = if (foto) ({ pilihFoto(w.id) }) else null
        val tile: View
        if (foto) {
            val pw = PhotoWidget(this, dp(26).toFloat())
            photoViews[w.id] = pw
            photoSz[w.id] = intArrayOf(tw, th)
            pw.tampil(photoBmps[w.id], false)
            if (photoBmps[w.id] == null) muatFoto(w.id)
            tile = pw
        } else {
            tile = viewWidget(w.kind, 26)
        }
        pasangW(tile, w, klik)
        if (!kecil) return tile
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.addView(tile, LinearLayout.LayoutParams(tw, max(th, dp(40))))
        if (lab) {
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.topMargin = dp(4)
            col.addView(label(namaWidget(w.kind)), lp)
        }
        pasangW(col, w, klik)
        return col
    }

    private fun hapusWidget(w: Item) {
        for (pg in tata.pages) pg.remove(w)
        if (w.kind == "aw" && w.wid >= 0) {
            try {
                awHost.deleteAppWidgetId(w.wid)
            } catch (e: Exception) {
            }
        }
        prefs.edit().remove("fotos_" + w.id).apply()
        simpanTata()
        rebuild()
    }

    private fun entriWidget(kind: String, nama: String, wdp: Int, hdp: Int): View {
        val e = LinearLayout(this)
        e.orientation = LinearLayout.VERTICAL
        e.gravity = Gravity.CENTER
        e.addView(viewWidget(kind, 20), LinearLayout.LayoutParams(dp(wdp), dp(hdp)))
        val t = tv(nama, 12f)
        t.gravity = Gravity.CENTER
        t.setPadding(0, dp(6), 0, 0)
        e.addView(t, LinearLayout.LayoutParams(MP, WC))
        e.setOnTouchListener(CellTouch(Ref(Item.WIDGET, kind, SRC_PICKER, null, null)))
        e.setOnClickListener {
            if (suppressClick) suppressClick = false else toast("Tahan lalu geser ke layar utama")
        }
        val lp = LinearLayout.LayoutParams(0, WC, 1f)
        lp.setMargins(dp(4), dp(8), dp(4), dp(8))
        e.layoutParams = lp
        return e
    }

    private fun viewPicker(): View {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.addView(judul("Widget"))
        box.addView(tv("Tahan widget lalu geser ke layar utama", 12f, Ui.w(160)))
        val r1 = LinearLayout(this)
        r1.addView(entriWidget("clockbig", "Jam besar", 150, 100))
        r1.addView(entriWidget("photo1", "Foto lebar", 150, 100))
        box.addView(r1)
        val r2 = LinearLayout(this)
        r2.addView(entriWidget("clock", "Jam analog", 100, 100))
        r2.addView(entriWidget("battery", "Baterai", 100, 100))
        r2.addView(entriWidget("photo2", "Foto kotak", 100, 100))
        box.addView(r2)
        box.addView(headerLib("Widget bawaan HP"))
        val provs = try {
            awm.installedProviders.sortedBy { it.loadLabel(packageManager).toString().lowercase() }.take(80)
        } catch (e: Exception) {
            emptyList()
        }
        for (pi in provs) {
            val row = LinearLayout(this)
            row.gravity = Gravity.CENTER_VERTICAL
            row.background = glass(GlassDrawable.CLEAR, 16)
            row.setPadding(dp(10), dp(8), dp(10), dp(8))
            val img = ImageView(this)
            img.scaleType = ImageView.ScaleType.FIT_CENTER
            try {
                img.setImageDrawable(pi.loadPreviewImage(this, 0) ?: pi.loadIcon(this, 0))
            } catch (e: Exception) {
            }
            row.addView(img, LinearLayout.LayoutParams(dp(72), dp(52)))
            val t = tv(pi.loadLabel(packageManager).toString(), 14f)
            t.setPadding(dp(12), 0, 0, 0)
            row.addView(t, LinearLayout.LayoutParams(0, WC, 1f))
            row.setOnTouchListener(CellTouch(Ref(Item.WIDGET, "aw:" + pi.provider.flattenToString(), SRC_PICKER, null, null)))
            row.setOnClickListener {
                if (suppressClick) suppressClick = false else toast("Tahan lalu geser ke layar utama")
            }
            val lp = LinearLayout.LayoutParams(MP, WC)
            lp.bottomMargin = dp(8)
            box.addView(row, lp)
        }
        val sv = ScrollView(this)
        sv.overScrollMode = View.OVER_SCROLL_NEVER
        sv.addView(box)
        sv.layoutParams = LinearLayout.LayoutParams(MP, resources.displayMetrics.heightPixels * 58 / 100)
        return sv
    }

    private fun awInfo(flat: String): AppWidgetProviderInfo? =
        try {
            awm.installedProviders.firstOrNull { it.provider.flattenToString() == flat }
        } catch (e: Exception) {
            null
        }

    private fun spansAw(info: AppWidgetProviderInfo?): IntArray {
        if (info == null || cellW <= 0 || cellH <= 0) return intArrayOf(2, 2)
        return intArrayOf(
            ceil(info.minWidth / cellW.toFloat()).toInt().coerceIn(1, cols),
            ceil(info.minHeight / cellH.toFloat()).toInt().coerceIn(1, rows)
        )
    }

    private fun viewAw(item: Item, wpx: Int, hpx: Int): View {
        val info = awm.getAppWidgetInfo(item.wid)
        if (info == null) {
            val t = tv("Widget tidak tersedia", 12f)
            t.gravity = Gravity.CENTER
            t.background = glass(GlassDrawable.CLEAR, 22)
            pasangW(t, item, null)
            return t
        }
        val hv = awHost.createView(this, item.wid, info)
        val dn = resources.displayMetrics.density
        val wd = (wpx / dn).toInt()
        val hd = (hpx / dn).toInt()
        hv.updateAppWidgetSize(null, wd, hd, wd, hd)
        hv.clipToOutline = true
        hv.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, dp(22).toFloat())
            }
        }
        val box = WidgetBox(this)
        box.isClickable = true
        box.addView(hv, FrameLayout.LayoutParams(MP, MP))
        val ct = CellTouch(Ref(Item.WIDGET, item.id, SRC_HOME, item, null))
        box.onFire = { x, y -> ct.begin(box, x, y) }
        box.onEvent = { e -> ct.onTouch(box, e) }
        return box
    }

    private fun mulaiBindAw(item: Item, page: Int, info: AppWidgetProviderInfo) {
        val id = awHost.allocateAppWidgetId()
        item.wid = id
        pendW = item
        pendPage = page
        pendInfo = info
        if (awm.bindAppWidgetIdIfAllowed(id, info.provider)) {
            konfigAw()
        } else {
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(i, 3)
            } catch (e: Exception) {
                batalAw()
            }
        }
    }

    private fun konfigAw() {
        val info = pendInfo ?: return
        val w = pendW ?: return
        if (info.configure != null) {
            try {
                awHost.startAppWidgetConfigureActivityForResult(this, w.wid, 0, 4, null)
            } catch (e: Exception) {
                selesaiAw()
            }
        } else {
            selesaiAw()
        }
    }

    private fun selesaiAw() {
        val w = pendW ?: return
        if (pendPage < tata.pages.size) tata.pages[pendPage].add(w)
        pendW = null
        pendInfo = null
        simpanTata()
        rebuild()
    }

    private fun batalAw() {
        val w = pendW
        if (w != null) {
            try {
                awHost.deleteAppWidgetId(w.wid)
            } catch (e: Exception) {
            }
        }
        pendW = null
        pendInfo = null
    }

    // ---------- Atur ukuran widget ----------

    private fun mulaiResize(item: Item) {
        selesaiResize()
        val p = tata.pageOf(item)
        if (p < 0) return
        rsItem = item
        rsPage = p
        rsC = item.col
        rsR = item.row
        rsSc = item.spanC(cols)
        rsSr = item.spanR(rows)
        val layer = View(this)
        layer.setOnTouchListener { _, e ->
            resizeTouch(e)
            true
        }
        overlay.addView(layer, FrameLayout.LayoutParams(MP, MP))
        rsLayer = layer
        val fr = View(this)
        val gd = GradientDrawable()
        gd.setStroke(dp(2), Color.WHITE)
        gd.cornerRadius = dp(26).toFloat()
        gd.setColor(Ui.w(18))
        fr.background = gd
        overlay.addView(fr, FrameLayout.LayoutParams(dp(10), dp(10)))
        rsFrame = fr
        for (i in 0 until 4) {
            val h = View(this)
            h.background = Ui.rounded(Color.WHITE, dp(10).toFloat())
            h.elevation = dp(4).toFloat()
            overlay.addView(h, FrameLayout.LayoutParams(dp(20), dp(20)))
            rsHandles.add(h)
        }
        rsPos()
        toast("Geser titik putih untuk ubah ukuran, ketuk di luar untuk selesai")
    }

    private fun rsPlace(h: View, x: Int, y: Int) {
        val lp = h.layoutParams as FrameLayout.LayoutParams
        lp.leftMargin = x - dp(10)
        lp.topMargin = y - dp(10)
        h.layoutParams = lp
    }

    private fun rsPos() {
        val fr = rsFrame ?: return
        if (rsHandles.size < 4) return
        ukurFrame()
        pager.getLocationOnScreen(tmp)
        val ox = tmp[0] - frameX
        val oy = tmp[1] - frameY
        val l = ox + gridPadX + rsC * cellW + dp(4)
        val t = oy + gridPadY + rsR * cellH + dp(4)
        val w = rsSc * cellW - dp(8)
        val h = rsSr * cellH - dp(8)
        val lp = fr.layoutParams as FrameLayout.LayoutParams
        lp.width = w
        lp.height = h
        lp.leftMargin = l
        lp.topMargin = t
        fr.layoutParams = lp
        rsPlace(rsHandles[0], l, t + h / 2)
        rsPlace(rsHandles[1], l + w, t + h / 2)
        rsPlace(rsHandles[2], l + w / 2, t)
        rsPlace(rsHandles[3], l + w / 2, t + h)
    }

    private fun resizeTouch(e: MotionEvent) {
        val it0 = rsItem ?: return
        val x = e.rawX
        val y = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                rsHandle = -1
                var best = dp(44).toFloat()
                for (i in 0 until rsHandles.size) {
                    val h = rsHandles[i]
                    h.getLocationOnScreen(tmp2)
                    val d = hypot(x - (tmp2[0] + h.width / 2f), y - (tmp2[1] + h.height / 2f))
                    if (d < best) {
                        best = d
                        rsHandle = i
                    }
                }
                if (rsHandle < 0) {
                    val f = rsFrame
                    if (f != null) {
                        f.getLocationOnScreen(tmp2)
                        val inside = x >= tmp2[0] && x <= tmp2[0] + f.width && y >= tmp2[1] && y <= tmp2[1] + f.height
                        if (!inside) selesaiResize()
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (rsHandle >= 0) {
                    pager.getLocationOnScreen(tmp)
                    val gx = Math.round((x - tmp[0] - gridPadX) / cellW.toFloat())
                    val gy = Math.round((y - tmp[1] - gridPadY) / cellH.toFloat())
                    var c = rsC
                    var r = rsR
                    var sc = rsSc
                    var sr = rsSr
                    when (rsHandle) {
                        0 -> {
                            val nc = gx.coerceIn(0, rsC + rsSc - 1)
                            sc = rsC + rsSc - nc
                            c = nc
                        }
                        1 -> sc = (gx - rsC).coerceIn(1, cols - rsC)
                        2 -> {
                            val nr = gy.coerceIn(0, rsR + rsSr - 1)
                            sr = rsR + rsSr - nr
                            r = nr
                        }
                        else -> sr = (gy - rsR).coerceIn(1, rows - rsR)
                    }
                    if (tata.free(tata.pages[rsPage], cols, rows, c, r, sc, sr, it0)) {
                        rsC = c
                        rsR = r
                        rsSc = sc
                        rsSr = sr
                        rsPos()
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (rsHandle >= 0) {
                    rsHandle = -1
                    it0.col = rsC
                    it0.row = rsR
                    it0.sc = rsSc
                    it0.sr = rsSr
                    simpanTata()
                    rebuild()
                }
            }
        }
    }

    private fun selesaiResize() {
        rsLayer?.let { overlay.removeView(it) }
        rsFrame?.let { overlay.removeView(it) }
        for (h in rsHandles) overlay.removeView(h)
        rsHandles.clear()
        rsLayer = null
        rsFrame = null
        rsItem = null
        rsHandle = -1
    }

    // ---------- Widget foto ----------

    private fun fotoList(id: String): List<Uri> =
        (prefs.getString("fotos_$id", "") ?: "").split("|").filter { it.isNotEmpty() }.map { Uri.parse(it) }

    @Suppress("DEPRECATION")
    private fun pilihFoto(id: String) {
        pickId = id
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

    private fun muatFoto(id: String) {
        val l = fotoList(id)
        if (l.isEmpty()) {
            photoBmps.remove(id)
            photoViews[id]?.tampil(null, false)
            return
        }
        val u = l[(photoIdx[id] ?: 0) % l.size]
        val sz = photoSz[id] ?: intArrayOf(400, 400)
        bg {
            val b = dekode(u, max(sz[0], 200), max(sz[1], 200))
            runOnUiThread {
                if (b != null) {
                    photoBmps[id] = b
                    photoViews[id]?.tampil(b, true)
                }
            }
        }
    }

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

    // ---------- Pusat Kontrol (tarik dari atas) ----------

    private fun siapCC(): ControlCenter {
        val ada = ccPanel
        if (ada != null) return ada
        val p = ControlCenter(this, topInset, navInset) { tutupCC(true) }
        p.alpha = 0f
        p.scaleX = 0.94f
        p.scaleY = 0.94f
        p.translationY = -dp(30).toFloat()
        overlay.addView(p, FrameLayout.LayoutParams(MP, MP))
        ccPanel = p
        return p
    }

    private fun bukaCC() {
        val p = siapCC()
        cekBlur()
        p.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(400).setInterpolator(quint).start()
    }

    private fun tutupCC(anim: Boolean) {
        val p = ccPanel ?: return
        ccPanel = null
        cekBlur()
        if (!anim) {
            overlay.removeView(p)
            return
        }
        p.animate().alpha(0f).scaleX(1.05f).scaleY(1.05f).setDuration(260)
            .withEndAction { overlay.removeView(p) }.start()
    }

    // ---------- Pusat notifikasi (tarik dari bawah) ----------

    private fun iconNotif(pkg: String): Drawable? {
        val a = apps.firstOrNull { it.pkg == pkg && it.mine }
        val b = if (a != null) bitmaps[a.key] else null
        if (b != null) return BitmapDrawable(resources, b)
        return try {
            packageManager.getApplicationIcon(pkg)
        } catch (e: Exception) {
            null
        }
    }

    private fun siapNotif(): NotifPanel {
        val ada = notifPanel
        if (ada != null) return ada
        val p = NotifPanel(
            this,
            { pkg -> iconNotif(pkg) },
            { pkg -> hidden.any { it.substringBefore("/") == pkg } },
            { tutupNotif(true) },
            {
                try {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                } catch (e: Exception) {
                    toast("Buka Pengaturan > Akses notifikasi")
                }
            },
            { bukaKunci() }
        )
        p.setInsets(topInset, navInset)
        p.translationY = frame.height.toFloat()
        overlay.addView(p, FrameLayout.LayoutParams(MP, MP))
        notifPanel = p
        p.refresh()
        NotifService.onChange = { runOnUiThread { notifPanel?.refresh() } }
        return p
    }

    private fun bukaNotif() {
        val p = siapNotif()
        cekBlur()
        p.animate().translationY(0f).setDuration(460).setInterpolator(quint).start()
    }

    private fun tutupNotif(anim: Boolean) {
        val p = notifPanel ?: return
        notifPanel = null
        NotifService.onChange = null
        cekBlur()
        if (!anim) {
            overlay.removeView(p)
            return
        }
        p.animate().translationY(frame.height.toFloat()).setDuration(340)
            .setInterpolator(AccelerateInterpolator(1.3f))
            .withEndAction { overlay.removeView(p) }.start()
    }

    // ---------- Buka app, launcher default, icon pack, bentuk ikon ----------

    private fun buka(a: App, v: View?) {
        tutupKeyboard()
        tutupFolder(false)
        tutupDaftar(false)
        val la = getSystemService(LauncherApps::class.java)
        var rect: Rect? = null
        var opts: Bundle? = null
        if (v != null && v.width > 0) {
            val loc = IntArray(2)
            v.getLocationOnScreen(loc)
            rect = Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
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

    private fun pilihBentuk() {
        AlertDialog.Builder(this).setTitle("Bentuk ikon").setItems(daftarBentuk) { _, w ->
            prefs.edit().putInt("shape", w).apply()
            refresh()
        }.show()
    }
}