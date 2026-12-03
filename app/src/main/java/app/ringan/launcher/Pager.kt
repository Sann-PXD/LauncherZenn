package app.ringan.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Halaman tanpa layer tumpang tindih: alpha & scale jadi ringan di GPU
class PageView(ctx: Context) : FrameLayout(ctx) {
    override fun hasOverlappingRendering(): Boolean = false
}

// Pager geser dengan snap halus dan efek zoom-out tipis saat pindah halaman
class Pager(ctx: Context) : HorizontalScrollView(ctx) {
    var pageW = 0
    var onPage: ((Int) -> Unit)? = null
    var onScroll: ((Int) -> Unit)? = null
    var onLong: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null
    private var flung = false
    private var lastPage = -1
    private var anim: ValueAnimator? = null

    // Kurva easeOutQuint: awal cepat, akhir sangat lembut
    private val ease = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private val det = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(e: MotionEvent) {
            onLong?.invoke()
        }

        // Geser ke bawah di area kosong = buka pencarian
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 != null && vy > 900f && abs(vy) > abs(vx) * 1.5f && e2.y - e1.y > 140f) {
                onSwipeDown?.invoke()
                return true
            }
            return false
        }
    })

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }

    private fun jumlah(): Int = (getChildAt(0) as? ViewGroup)?.childCount ?: 0

    fun halaman(): Int = if (pageW > 0) (scrollX.toFloat() / pageW).roundToInt() else 0

    // Pindah ke halaman dengan animasi easeOutQuint
    fun go(page: Int, durasi: Long = 400L) {
        if (pageW <= 0) return
        val maxPage = max(0, jumlah() - 1)
        val x = page.coerceIn(0, maxPage) * pageW
        anim?.cancel()
        if (x == scrollX) return
        val a = ValueAnimator.ofInt(scrollX, x)
        a.duration = durasi
        a.interpolator = ease
        a.addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
        a.start()
        anim = a
    }

    // Zoom-out tipis + redup untuk halaman yang menjauh dari tengah
    fun efek() {
        val c = getChildAt(0) as? ViewGroup ?: return
        if (pageW <= 0) return
        for (i in 0 until c.childCount) {
            val v = c.getChildAt(i)
            val a = min(1f, abs((scrollX - i * pageW).toFloat() / pageW))
            val s = 1f - 0.1f * a
            v.scaleX = s
            v.scaleY = s
            v.alpha = 1f - 0.55f * a
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            flung = false
            anim?.cancel()
        }
        return super.onInterceptTouchEvent(ev)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        det.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            flung = false
            anim?.cancel()
        }
        val r = super.onTouchEvent(e)
        val a = e.actionMasked
        if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && !flung) snap(0)
        return r
    }

    // Fling tidak meluncur bebas, langsung snap ke halaman tujuan
    override fun fling(velocityX: Int) {
        flung = true
        snap(velocityX)
    }

    private fun snap(v: Int) {
        if (pageW <= 0) return
        val cur = scrollX.toFloat() / pageW
        val t = when {
            v > 400 -> floor(cur).toInt() + 1
            v < -400 -> ceil(cur).toInt() - 1
            else -> cur.roundToInt()
        }
        go(t)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        efek()
        onScroll?.invoke(l)
        if (pageW > 0) {
            val p = (l.toFloat() / pageW).roundToInt()
            if (p != lastPage) {
                lastPage = p
                onPage?.invoke(p)
            }
        }
    }
}
