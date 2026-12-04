package app.ringan.launcher

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import kotlin.math.min

object Ui {
    fun rounded(color: Int, r: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = r
        return g
    }

    fun topRounded(color: Int, r: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        return g
    }

    // Putih dengan alpha a (0..255)
    fun w(a: Int): Int = Color.argb(a, 255, 255, 255)
}

// Liquid glass: isi tembus pandang, sorot atas, dan pinggiran terang bergradien
class GlassDrawable(private val rad: Float, private val style: Int, private val rim: Float) : Drawable() {
    companion object {
        const val LIGHT = 0
        const val DARK = 1
        const val WIDGET = 2
        const val RIM = 3
        const val CLEAR = 4   // sangat bening, wallpaper tembus
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hi = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val er = RectF()
    private val clip = Path()
    private var rr = rad

    init {
        edge.style = Paint.Style.STROKE
        edge.strokeWidth = rim
    }

    override fun onBoundsChange(b: Rect) {
        r.set(b)
        er.set(r.left + rim / 2, r.top + rim / 2, r.right - rim / 2, r.bottom - rim / 2)
        rr = min(rad, min(r.width(), r.height()) / 2f)
        clip.reset()
        clip.addRoundRect(r, rr, rr, Path.Direction.CW)
        val t = r.top
        val bt = r.bottom
        val cl = Shader.TileMode.CLAMP
        fill.shader = when (style) {
            LIGHT -> LinearGradient(0f, t, 0f, bt, Ui.w(70), Ui.w(22), cl)
            CLEAR -> LinearGradient(0f, t, 0f, bt, Ui.w(46), Ui.w(12), cl)
            DARK -> LinearGradient(0f, t, 0f, bt, Color.argb(150, 40, 40, 46), Color.argb(130, 14, 14, 16), cl)
            WIDGET -> LinearGradient(r.left, t, r.right, bt, Color.argb(255, 24, 24, 26), Color.argb(255, 6, 6, 7), cl)
            else -> null
        }
        hi.shader = LinearGradient(
            0f, t, 0f, t + r.height() * 0.5f,
            Ui.w(if (style == WIDGET) 24 else if (style == CLEAR) 64 else 52), Ui.w(0), cl
        )
        val cs = if (style == WIDGET) {
            intArrayOf(
                Color.argb(255, 196, 196, 200), Color.argb(255, 92, 92, 96),
                Color.argb(255, 92, 92, 96), Color.argb(255, 172, 172, 176)
            )
        } else {
            intArrayOf(Ui.w(240), Ui.w(40), Ui.w(40), Ui.w(180))
        }
        edge.shader = LinearGradient(r.left, t, r.right, bt, cs, floatArrayOf(0f, 0.38f, 0.62f, 1f), cl)
    }

    override fun draw(c: Canvas) {
        if (style != RIM) c.drawRoundRect(r, rr, rr, fill)
        c.save()
        c.clipPath(clip)
        c.drawRect(r.left, r.top, r.right, r.top + r.height() * 0.5f, hi)
        c.restore()
        c.drawRoundRect(er, rr - rim / 2, rr - rim / 2, edge)
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(cf: ColorFilter?) {}

    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

// Ubin folder ala HyperOS. mode 0: latar polos (1x1), 1: berpadding tanpa latar (latar kaca dari luar), 2: tanpa latar & padding
class FolderTileView(
    ctx: Context,
    private val bms: List<Bitmap?>,
    private val gc: Int,
    private val gr: Int,
    private val mode: Int
) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        bg.color = Ui.w(85)
    }

    private fun pad(): Float = if (mode == 2) 0f else min(width, height) * (if (mode == 0) 0.08f else 0.05f)

    private fun cell(): Float {
        val pd = pad()
        return min((width - 2 * pd) / gc, (height - 2 * pd) / gr)
    }

    private fun ox(c: Float): Float = (width - c * gc) / 2f

    private fun oy(c: Float): Float = (height - c * gr) / 2f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (mode == 0) {
            val rad = min(w, h) * 0.22f
            c.drawRoundRect(0f, 0f, w, h, rad, rad, bg)
        }
        val cl = cell()
        if (cl <= 0f) return
        val x0 = ox(cl)
        val y0 = oy(cl)
        val ic = cl * 0.84f
        val gap = (cl - ic) / 2f
        val n = min(bms.size, gc * gr)
        for (i in 0 until n) {
            val b = bms[i] ?: continue
            val x = x0 + (i % gc) * cl + gap
            val y = y0 + (i / gc) * cl + gap
            rect.set(x, y, x + ic, y + ic)
            c.drawBitmap(b, null, rect, p)
        }
    }

    // Index ikon yang disentuh, atau -1
    fun hit(x: Float, y: Float): Int {
        val cl = cell()
        if (cl <= 0f) return -1
        if (x < ox(cl) || y < oy(cl)) return -1
        val col = ((x - ox(cl)) / cl).toInt()
        val row = ((y - oy(cl)) / cl).toInt()
        if (col !in 0 until gc || row !in 0 until gr) return -1
        val i = row * gc + col
        return if (i < bms.size && bms[i] != null) i else -1
    }
}

// Ikon kaca pembesar untuk tombol cari
class SearchIconView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.color = Ui.w(235)
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        p.strokeWidth = s * 0.12f
        c.drawCircle(s * 0.42f, s * 0.42f, s * 0.32f, p)
        c.drawLine(s * 0.65f, s * 0.65f, s * 0.9f, s * 0.9f, p)
    }
}
