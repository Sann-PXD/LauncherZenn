package app.ringan.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView

class PhotoWidget(ctx: Context, private val radius: Float) : FrameLayout(ctx) {
    private val front = ImageView(ctx)
    private val back = ImageView(ctx)
    private val hint = TextView(ctx)

    init {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        setBackgroundColor(Color.argb(60, 255, 255, 255))
        front.scaleType = ImageView.ScaleType.CENTER_CROP
        back.scaleType = ImageView.ScaleType.CENTER_CROP
        hint.text = "Ketuk untuk pilih foto"
        hint.setTextColor(Color.WHITE)
        hint.textSize = 13f
        hint.gravity = Gravity.CENTER
        val mp = ViewGroup.LayoutParams.MATCH_PARENT
        addView(back, LayoutParams(mp, mp))
        addView(front, LayoutParams(mp, mp))
        addView(hint, LayoutParams(mp, mp))
        foreground = GlassDrawable(radius, GlassDrawable.RIM, 2.2f * ctx.resources.displayMetrics.density)
    }

    // Lepas gambar dari memori tanpa menampilkan teks petunjuk (dipakai saat memori sempit)
    fun lepas() {
        front.animate().cancel()
        front.setImageBitmap(null)
        back.setImageBitmap(null)
    }

    fun tampil(b: Bitmap?, animasi: Boolean) {
        hint.visibility = if (b == null) View.VISIBLE else View.GONE
        if (!animasi || b == null) {
            front.animate().cancel()
            front.alpha = 1f
            front.setImageBitmap(b)
            return
        }
        back.setImageBitmap(b)
        front.animate().alpha(0f).setDuration(700).withEndAction {
            front.setImageBitmap(b)
            front.alpha = 1f
        }.start()
    }
}
