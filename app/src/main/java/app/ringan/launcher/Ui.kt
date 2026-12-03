package app.ringan.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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

    // Sudut membulat hanya di atas (untuk bottom sheet)
    fun topRounded(color: Int, r: Float): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        return g
    }
}

// Ubin folder ala HyperOS: grid ikon gc x gr, bisa dengan/ tanpa latar
class FolderTileView(
    ctx: Context,
    private val bms: List<Bitmap?>,
    private val gc: Int,
    private val gr: Int,
    private val withBg: Boolean
) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    init {
        bg.color = 0x55FFFFFF
    }

    private fun pad(): Float = if (withBg) min(width, height) * 0.08f else 0f

    private fun cell(): Float {
        val pd = pad()
        return min((width - 2 * pd) / gc, (height - 2 * pd) / gr)
    }

    private fun ox(c: Float): Float = (width - c * gc) / 2f

    private fun oy(c: Float): Float = (height - c * gr) / 2f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (withBg) {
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
