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

class PageView(ctx: Context) : FrameLayout(ctx) {
    override fun hasOverlappingRendering(): Boolean = false
}

// Pager halaman: snap halus, zoom-out + miring 3D + redup. Tanpa layer GPU (hemat RAM)
class Pager(ctx: Context) : HorizontalScrollView(ctx) {
    var pageW = 0
    var onPage: ((Int) -> Unit)? = null
    var onScroll: ((Int) -> Unit)? = null
    var onLong: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null
    private var flung = false
    private var lastPage = -1
    private var anim: ValueAnimator? = null
    private val dens = ctx.resources.displayMetrics.density
    private val ease = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private val det = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onLongPress(e: MotionEvent) {
            onLong?.invoke()
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 == null || abs(vy) < 900f || abs(vy) < abs(vx) * 1.5f) return false
            if (vy > 0 && e2.y - e1.y > 140f) {
                onSwipeDown?.invoke()
                return true
            }
            if (vy < 0 && e1.y - e2.y > 140f) {
                onSwipeUp?.invoke()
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

    fun go(page: Int, durasi: Long = 420L) {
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

    fun efek() {
        val c = getChildAt(0) as? ViewGroup ?: return
        if (pageW <= 0) return
        for (i in 0 until c.childCount) {
            val v = c.getChildAt(i)
            val o = ((scrollX - i * pageW).toFloat() / pageW).coerceIn(-1f, 1f)
            val e = abs(o)
            val sm = e * e * (3f - 2f * e)
            val s = 1f - 0.22f * sm
            v.cameraDistance = 12000f * dens
            v.pivotX = v.width / 2f
            v.pivotY = v.height / 2f
            v.rotationY = -o * 16f
            v.scaleX = s
            v.scaleY = s
            v.alpha = 1f - 0.72f * sm
            v.translationX = o * pageW * 0.07f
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

// Dock yang bisa digeser kiri-kanan (beberapa slide)
class DockPager(ctx: Context) : HorizontalScrollView(ctx) {
    var pageW = 0
    var onPage: ((Int) -> Unit)? = null
    private var flung = false
    private var lastPage = -1

    init {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }

    fun halaman(): Int = if (pageW > 0) (scrollX.toFloat() / pageW).roundToInt() else 0

    fun go(page: Int) {
        if (pageW <= 0) return
        val maxPage = max(0, ((getChildAt(0)?.width ?: 0) / pageW) - 1)
        smoothScrollTo(page.coerceIn(0, maxPage) * pageW, 0)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) flung = false
        val r = super.onTouchEvent(e)
        val a = e.actionMasked
        if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && !flung) snap(0)
        return r
    }

    override fun fling(velocityX: Int) {
        flung = true
        snap(velocityX)
    }

    private fun snap(v: Int) {
        if (pageW <= 0) return
        val cur = scrollX.toFloat() / pageW
        val t = when {
            v > 300 -> floor(cur).toInt() + 1
            v < -300 -> ceil(cur).toInt() - 1
            else -> cur.roundToInt()
        }
        go(t)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        if (pageW > 0) {
            val p = min(max(0, (l.toFloat() / pageW).roundToInt()), 99)
            if (p != lastPage) {
                lastPage = p
                onPage?.invoke(p)
            }
        }
    }
}
