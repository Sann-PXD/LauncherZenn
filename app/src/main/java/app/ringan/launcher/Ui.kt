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

// Ikon folder: kotak transparan berisi pratinjau 4 app (2x2)
class FolderIconView(ctx: Context, private val bms: List<Bitmap?>) : View(ctx) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    init {
        bg.color = 0x55FFFFFF
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        c.drawRoundRect(0f, 0f, w, height.toFloat(), w * 0.22f, w * 0.22f, bg)
        val pad = w * 0.1f
        val gap = w * 0.06f
        val s = (w - 2 * pad - gap) / 2f
        for (i in 0 until min(4, bms.size)) {
            val b = bms[i] ?: continue
            val x = pad + (i % 2) * (s + gap)
            val y = pad + (i / 2) * (s + gap)
            c.drawBitmap(b, null, RectF(x, y, x + s, y + s), p)
        }
    }
}
