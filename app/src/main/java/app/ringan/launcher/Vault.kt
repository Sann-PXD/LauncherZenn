package app.ringan.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

// Ikon gembok kecil
class LockIconView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        p.color = Color.WHITE
        p.style = Paint.Style.FILL
        rf.set(.18f * s, .46f * s, .82f * s, .9f * s)
        c.drawRoundRect(rf, .1f * s, .1f * s, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * .09f
        p.strokeCap = Paint.Cap.ROUND
        rf.set(.3f * s, .1f * s, .7f * s, .52f * s)
        c.drawArc(rf, 180f, 180f, false, p)
        c.drawLine(.3f * s, .31f * s, .3f * s, .48f * s, p)
        c.drawLine(.7f * s, .31f * s, .7f * s, .48f * s, p)
    }
}

// Papan kode 4 angka ala iPhone. onKode true = benar (papan ditutup), false = salah (bergetar)
class PinPad(
    ctx: Context,
    judul: String,
    sub: String,
    private val onKode: (String) -> Boolean,
    private val onTutup: () -> Unit
) : FrameLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val kode = StringBuilder()
    private val dots = LinearLayout(ctx)
    private val box = LinearLayout(ctx)
    private var kunci = false

    private fun dp(v: Int) = (v * d).toInt()

    init {
        setBackgroundColor(Color.argb(215, 0, 0, 0))
        isClickable = true
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        val t = TextView(ctx)
        t.text = judul
        t.textSize = 22f
        t.setTextColor(Color.WHITE)
        t.typeface = android.graphics.Typeface.DEFAULT_BOLD
        box.addView(t)
        val s = TextView(ctx)
        s.text = sub
        s.textSize = 14f
        s.setTextColor(Ui.w(170))
        s.setPadding(0, dp(6), 0, dp(22))
        box.addView(s)
        dots.gravity = Gravity.CENTER
        for (i in 0 until 4) {
            val v = View(ctx)
            val lp = LinearLayout.LayoutParams(dp(14), dp(14))
            lp.setMargins(dp(9), 0, dp(9), 0)
            dots.addView(v, lp)
        }
        perbarui()
        val lpd = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpd.bottomMargin = dp(26)
        box.addView(dots, lpd)
        val baris = arrayOf(
            arrayOf("1", "2", "3"), arrayOf("4", "5", "6"),
            arrayOf("7", "8", "9"), arrayOf("", "0", "⌫")
        )
        for (r in baris) {
            val row = LinearLayout(ctx)
            for (k in r) {
                val lp = LinearLayout.LayoutParams(dp(74), dp(74))
                lp.setMargins(dp(10), dp(8), dp(10), dp(8))
                if (k.isEmpty()) row.addView(View(ctx), lp) else row.addView(tombol(k), lp)
            }
            box.addView(row)
        }
        val b = TextView(ctx)
        b.text = "Batal"
        b.textSize = 16f
        b.setTextColor(Color.WHITE)
        b.setPadding(dp(24), dp(18), dp(24), dp(8))
        b.setOnClickListener { onTutup() }
        box.addView(b)
        addView(box, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        alpha = 0f
        scaleX = 1.04f
        scaleY = 1.04f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(PathInterpolator(0.22f, 1f, 0.36f, 1f)).start()
    }

    private fun tombol(k: String): View {
        val t = TextView(context)
        t.text = k
        t.textSize = if (k == "⌫") 22f else 28f
        t.setTextColor(Color.WHITE)
        t.gravity = Gravity.CENTER
        t.background = GlassDrawable(dp(37).toFloat(), GlassDrawable.CC, d * 1.3f)
        t.setOnClickListener { if (k == "⌫") hapus() else tekan(k) }
        t.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }
            false
        }
        return t
    }

    private fun perbarui() {
        for (i in 0 until dots.childCount) {
            dots.getChildAt(i).background = Ui.rounded(if (i < kode.length) Color.WHITE else Ui.w(70), dp(7).toFloat())
        }
    }

    private fun hapus() {
        if (kunci || kode.isEmpty()) return
        kode.setLength(kode.length - 1)
        perbarui()
    }

    private fun tekan(c: String) {
        if (kunci || kode.length >= 4) return
        kode.append(c)
        perbarui()
        if (kode.length == 4) {
            kunci = true
            val k = kode.toString()
            postDelayed({
                if (onKode(k)) {
                    onTutup()
                } else {
                    goyang()
                    kode.setLength(0)
                    perbarui()
                    kunci = false
                }
            }, 140)
        }
    }

    private fun goyang() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val a = dp(14).toFloat()
        box.animate().translationX(a).setDuration(55).withEndAction {
            box.animate().translationX(-a).setDuration(75).withEndAction {
                box.animate().translationX(0f).setDuration(55).start()
            }.start()
        }.start()
    }
}
