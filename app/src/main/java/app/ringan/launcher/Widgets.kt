package app.ringan.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.*
import android.os.BatteryManager
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

// Jam besar angka tanpa latar: angkanya sendiri liquid glass. Mengikuti jam & format 12/24 jam HP
class ClockBigView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val s = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dk = Paint(Paint.ANTI_ALIAS_FLAG)
    private val b = Rect()
    private var txt = ""
    private val rc = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = upd()
    }

    init {
        val tf = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        for (x in arrayOf(p, s, dk)) {
            x.typeface = tf
            x.textScaleX = 0.72f
        }
        s.style = Paint.Style.STROKE
        s.strokeWidth = 1.8f * d
        dk.style = Paint.Style.STROKE
        dk.strokeWidth = 4f * d
        dk.color = Color.argb(46, 0, 0, 0)
        upd()
    }

    private fun upd() {
        val f = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        txt = SimpleDateFormat(f, Locale.getDefault()).format(Date())
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter(Intent.ACTION_TIME_TICK)
        f.addAction(Intent.ACTION_TIME_CHANGED)
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED)
        context.registerReceiver(rc, f)
        upd()
    }

    override fun onDetachedFromWindow() {
        try {
            context.unregisterReceiver(rc)
        } catch (e: Exception) {
        }
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.textSize = 100f
        p.getTextBounds(txt, 0, txt.length, b)
        if (b.width() <= 0 || b.height() <= 0) return
        val k = min(w * 0.92f / b.width(), h * 0.8f / b.height())
        val ts = 100f * k
        p.textSize = ts
        s.textSize = ts
        dk.textSize = ts
        p.getTextBounds(txt, 0, txt.length, b)
        val x = (w - b.width()) / 2f - b.left
        val y = (h - b.height()) / 2f - b.top
        val top = y + b.top
        val bot = y + b.bottom
        c.drawText(txt, x, y, dk)
        p.shader = LinearGradient(0f, top, 0f, bot, Ui.w(165), Ui.w(40), Shader.TileMode.CLAMP)
        c.drawText(txt, x, y, p)
        s.shader = LinearGradient(x, top, x + b.width(), bot, Ui.w(255), Ui.w(60), Shader.TileMode.CLAMP)
        c.drawText(txt, x, y, s)
    }
}

// Jam analog: jarum bergerak halus (30 fps) hanya saat terlihat; di luar layar cek 2x per detik saja
class AnalogClockView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vis = Rect()
    private var aktif = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!aktif) return
            val tampak = getGlobalVisibleRect(vis) && vis.width() > width / 3
            if (tampak) invalidate()
            postDelayed(this, if (tampak) 33L else 500L)
        }
    }

    init {
        disc.color = Ui.w(26)
        line.style = Paint.Style.STROKE
        line.strokeCap = Paint.Cap.ROUND
        dot.color = Color.WHITE
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        aktif = true
        removeCallbacks(ticker)
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        aktif = false
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        aktif = visibility == VISIBLE
        removeCallbacks(ticker)
        if (aktif) post(ticker)
    }

    private fun hand(c: Canvas, cx: Float, cy: Float, deg: Float, len: Float, wd: Float, a: Int) {
        c.save()
        c.rotate(deg, cx, cy)
        line.color = Ui.w(a)
        line.strokeWidth = wd
        c.drawLine(cx, cy + len * 0.14f, cx, cy - len, line)
        c.restore()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = min(cx, cy) * 0.82f
        c.drawCircle(cx, cy, r, disc)
        for (i in 0 until 12) {
            val big = i % 3 == 0
            val a = Math.toRadians(i * 30.0)
            val sn = sin(a).toFloat()
            val cs = cos(a).toFloat()
            val r0 = r * (if (big) 0.74f else 0.82f)
            val r1 = r * 0.92f
            line.color = Ui.w(235)
            line.strokeWidth = (if (big) 2.6f else 1.6f) * d
            c.drawLine(cx + sn * r0, cy - cs * r0, cx + sn * r1, cy - cs * r1, line)
        }
        val now = System.currentTimeMillis()
        val t = (now + TimeZone.getDefault().getOffset(now)) % 43200000L
        hand(c, cx, cy, t / 43200000f * 360f, r * 0.5f, 4.4f * d, 255)
        hand(c, cx, cy, (t % 3600000L) / 3600000f * 360f, r * 0.78f, 3f * d, 255)
        hand(c, cx, cy, (t % 60000L) / 60000f * 360f, r * 0.9f, 1.3f * d, 210)
        c.drawCircle(cx, cy, 3.4f * d, dot)
    }
}

// Baterai ala iPhone: cincin + ikon HP + persen
class BatteryView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private var pct = 50
    private var chg = false
    private val track = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val phone = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tx = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val rc = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = baca(i)
    }

    init {
        track.style = Paint.Style.STROKE
        track.color = Ui.w(60)
        arc.style = Paint.Style.STROKE
        arc.strokeCap = Paint.Cap.ROUND
        phone.style = Paint.Style.STROKE
        phone.color = Color.WHITE
        phone.strokeWidth = 1.7f * d
        tx.color = Color.WHITE
        tx.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun baca(i: Intent?) {
        if (i == null) return
        val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        pct = if (s > 0) l * 100 / s else l
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        chg = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        baca(context.registerReceiver(rc, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
    }

    override fun onDetachedFromWindow() {
        try {
            context.unregisterReceiver(rc)
        } catch (e: Exception) {
        }
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val m = min(w, h)
        val pad = m * 0.12f
        val rr = m * 0.2f
        val cx = pad + rr
        val cy = pad + rr
        track.strokeWidth = rr * 0.26f
        arc.strokeWidth = rr * 0.26f
        arc.color = if (chg) 0xFF30D158.toInt() else Color.WHITE
        rect.set(cx - rr, cy - rr, cx + rr, cy + rr)
        c.drawArc(rect, 0f, 360f, false, track)
        c.drawArc(rect, -90f, 360f * pct / 100f, false, arc)
        val pw = rr * 0.5f
        val ph = rr * 0.9f
        c.drawRoundRect(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2, pw * 0.25f, pw * 0.25f, phone)
        tx.textSize = m * 0.26f
        c.drawText("$pct%", pad, h - pad, tx)
    }
}

// Pembungkus widget bawaan HP: tahan lama mencegat sentuhan untuk menu/geser
class WidgetBox(ctx: Context) : FrameLayout(ctx) {
    var onFire: ((Float, Float) -> Unit)? = null
    var onEvent: ((MotionEvent) -> Unit)? = null
    private var fired = false
    private var sx = 0f
    private var sy = 0f
    private var lp: Runnable? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private fun batalLp() {
        lp?.let { removeCallbacks(it) }
        lp = null
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                sx = e.rawX
                sy = e.rawY
                val r = Runnable {
                    fired = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onFire?.invoke(sx, sy)
                }
                lp = r
                postDelayed(r, 380)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!fired && hypot(e.rawX - sx, e.rawY - sy) > slop) batalLp()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> batalLp()
        }
        return fired
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (fired) {
            onEvent?.invoke(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) fired = false
            return true
        }
        return super.onTouchEvent(e)
    }
}
