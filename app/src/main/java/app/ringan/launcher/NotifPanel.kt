package app.ringan.launcher

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

// Riwayat notifikasi: naik dari bawah. Gembok di kiri atas membuka app tersembunyi (perlu kode)
class NotifPanel(
    ctx: Context,
    private val iconFor: (String) -> Drawable?,
    private val sembunyi: (String) -> Boolean,
    private val onClose: () -> Unit,
    private val onAkses: () -> Unit,
    private val onKunci: () -> Unit
) : FrameLayout(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val col = LinearLayout(ctx)
    private val date = TextView(ctx)
    private val time = TextView(ctx)
    private val list = LinearLayout(ctx)
    private val clear = TextView(ctx)
    private val lockBtn = FrameLayout(ctx)
    private var y0 = 0f
    private val rc = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = head()
    }

    private fun dp(v: Int) = (v * d).toInt()

    init {
        setBackgroundColor(Color.argb(150, 0, 0, 0))
        isClickable = true
        col.orientation = LinearLayout.VERTICAL
        val mp = ViewGroup.LayoutParams.MATCH_PARENT
        val wc = ViewGroup.LayoutParams.WRAP_CONTENT

        val header = LinearLayout(ctx)
        header.orientation = LinearLayout.VERTICAL
        header.gravity = Gravity.CENTER_HORIZONTAL
        val handle = View(ctx)
        handle.background = Ui.rounded(Ui.w(130), dp(2).toFloat())
        val lpH = LinearLayout.LayoutParams(dp(44), dp(4))
        lpH.bottomMargin = dp(10)
        header.addView(handle, lpH)
        date.setTextColor(Ui.w(215))
        date.textSize = 17f
        date.gravity = Gravity.CENTER
        time.setTextColor(Color.WHITE)
        time.textSize = 80f
        time.gravity = Gravity.CENTER
        time.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        header.addView(date, LinearLayout.LayoutParams(mp, wc))
        header.addView(time, LinearLayout.LayoutParams(mp, wc))
        header.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> y0 = e.rawY
                MotionEvent.ACTION_MOVE -> translationY = max(0f, e.rawY - y0)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (translationY > height * 0.2f) onClose() else animate().translationY(0f).setDuration(260).start()
                }
            }
            true
        }
        col.addView(header, LinearLayout.LayoutParams(mp, wc))

        list.orientation = LinearLayout.VERTICAL
        val sv = ScrollView(ctx)
        sv.isVerticalScrollBarEnabled = false
        sv.overScrollMode = OVER_SCROLL_NEVER
        sv.addView(list)
        val lpS = LinearLayout.LayoutParams(mp, 0, 1f)
        lpS.topMargin = dp(12)
        col.addView(sv, lpS)

        clear.text = "Hapus semua"
        clear.setTextColor(Color.WHITE)
        clear.textSize = 13f
        clear.gravity = Gravity.CENTER
        clear.setPadding(dp(20), 0, dp(20), 0)
        clear.background = GlassDrawable(dp(18).toFloat(), GlassDrawable.LIGHT, dp(1) * 1.3f)
        clear.setOnClickListener { hapusSemua() }
        val lpC = LinearLayout.LayoutParams(wc, dp(36))
        lpC.gravity = Gravity.CENTER_HORIZONTAL
        lpC.topMargin = dp(10)
        col.addView(clear, lpC)
        addView(col, LayoutParams(mp, mp))

        // Gembok kiri atas
        val li = LockIconView(ctx)
        lockBtn.addView(li, LayoutParams(dp(20), dp(20), Gravity.CENTER))
        lockBtn.background = GlassDrawable(dp(20).toFloat(), GlassDrawable.CC, dp(1) * 1.2f)
        lockBtn.setOnClickListener { onKunci() }
        val lpL = LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.START)
        lpL.leftMargin = dp(16)
        lpL.topMargin = dp(40)
        addView(lockBtn, lpL)
        head()
    }

    fun setInsets(top: Int, bot: Int) {
        col.setPadding(dp(16), top + dp(14), dp(16), bot + dp(14))
        val lp = lockBtn.layoutParams as LayoutParams
        lp.topMargin = top + dp(10)
        lockBtn.layoutParams = lp
    }

    private fun head() {
        val f = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        time.text = SimpleDateFormat(f, Locale.getDefault()).format(Date())
        date.text = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val f = IntentFilter(Intent.ACTION_TIME_TICK)
        f.addAction(Intent.ACTION_TIME_CHANGED)
        context.registerReceiver(rc, f)
        head()
    }

    override fun onDetachedFromWindow() {
        try {
            context.unregisterReceiver(rc)
        } catch (e: Exception) {
        }
        super.onDetachedFromWindow()
    }

    private fun tv(t: String, sp: Float, color: Int, bold: Boolean): TextView {
        val x = TextView(context)
        x.text = t
        x.textSize = sp
        x.setTextColor(color)
        if (bold) x.typeface = Typeface.DEFAULT_BOLD
        return x
    }

    private fun ago(t: Long): String {
        val m = (System.currentTimeMillis() - t) / 60000
        return if (m < 1) "sekarang" else if (m < 60) "$m mnt" else if (m < 1440) "${m / 60} j" else "${m / 1440} h"
    }

    private fun hapusSemua() {
        val svc = NotifService.inst ?: return
        val n = list.childCount
        if (n == 0) return
        clear.isEnabled = false
        clear.animate().alpha(0f).setDuration(200).start()
        for (i in 0 until n) {
            val v = list.getChildAt(i)
            val last = i == n - 1
            val arah = if (i % 2 == 0) width.toFloat() else -width.toFloat()
            v.animate()
                .translationX(arah)
                .alpha(0f)
                .setStartDelay(i * 80L)
                .setDuration(300)
                .setInterpolator(AccelerateInterpolator(1.4f))
                .withEndAction {
                    if (last) {
                        svc.cancelAllNotifications()
                        clear.isEnabled = true
                        clear.alpha = 1f
                        refresh()
                    }
                }
                .start()
        }
    }

    fun refresh() {
        list.removeAllViews()
        val svc = NotifService.inst
        val mp = ViewGroup.LayoutParams.MATCH_PARENT
        val wc = ViewGroup.LayoutParams.WRAP_CONTENT
        if (svc == null) {
            clear.visibility = View.GONE
            val t = tv("Aktifkan akses notifikasi supaya notifikasi tampil di sini", 14f, Ui.w(220), false)
            t.gravity = Gravity.CENTER
            list.addView(t, LinearLayout.LayoutParams(mp, wc))
            val b = tv("Buka pengaturan", 14f, Color.WHITE, true)
            b.gravity = Gravity.CENTER
            b.background = GlassDrawable(dp(20).toFloat(), GlassDrawable.LIGHT, dp(1) * 1.3f)
            b.setOnClickListener { onAkses() }
            val lp = LinearLayout.LayoutParams(wc, dp(40))
            lp.gravity = Gravity.CENTER_HORIZONTAL
            lp.topMargin = dp(14)
            b.setPadding(dp(22), 0, dp(22), 0)
            list.addView(b, lp)
            return
        }
        val arr: Array<StatusBarNotification> = try {
            svc.activeNotifications ?: emptyArray()
        } catch (e: Exception) {
            emptyArray()
        }
        // Notifikasi dari app tersembunyi tidak ditampilkan
        val l = arr.filter {
            !it.isOngoing && (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 && !sembunyi(it.packageName)
        }.sortedByDescending { it.postTime }
        clear.visibility = if (l.isEmpty()) View.GONE else View.VISIBLE
        if (l.isEmpty()) {
            val t = tv("Tidak ada notifikasi", 15f, Ui.w(170), false)
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(40), 0, 0)
            list.addView(t, LinearLayout.LayoutParams(mp, wc))
        }
        for (n in l) list.addView(card(n, svc), LinearLayout.LayoutParams(mp, wc).also { it.bottomMargin = dp(8) })
    }

    private fun card(n: StatusBarNotification, svc: NotifService): View {
        val nt = n.notification
        val ex = nt.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val txt = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val pm = context.packageManager
        val app = try {
            pm.getApplicationLabel(pm.getApplicationInfo(n.packageName, 0)).toString()
        } catch (e: Exception) {
            n.packageName
        }
        val c = LinearLayout(context)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(14), dp(12), dp(14), dp(12))
        c.background = GlassDrawable(dp(22).toFloat(), GlassDrawable.DARK, dp(1) * 1.2f)

        val top = LinearLayout(context)
        top.gravity = Gravity.CENTER_VERTICAL
        val ic = ImageView(context)
        ic.setImageDrawable(iconFor(n.packageName))
        top.addView(ic, LinearLayout.LayoutParams(dp(20), dp(20)))
        val an = tv(app.uppercase(), 11.5f, Ui.w(170), true)
        an.setPadding(dp(8), 0, 0, 0)
        an.maxLines = 1
        top.addView(an, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(tv(ago(n.postTime), 11.5f, Ui.w(150), false))
        c.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (title.isNotEmpty()) {
            val t = tv(title, 15f, Color.WHITE, true)
            t.maxLines = 1
            t.ellipsize = TextUtils.TruncateAt.END
            t.setPadding(0, dp(6), 0, 0)
            c.addView(t)
        }
        if (txt.isNotEmpty()) {
            val t = tv(txt, 14f, Ui.w(215), false)
            t.maxLines = 3
            t.ellipsize = TextUtils.TruncateAt.END
            c.addView(t)
        }

        c.setOnClickListener {
            try {
                nt.contentIntent?.send()
            } catch (e: Exception) {
            }
            if ((nt.flags and Notification.FLAG_AUTO_CANCEL) != 0) svc.cancelNotification(n.key)
            onClose()
        }
        c.setOnTouchListener(object : View.OnTouchListener {
            var x0 = 0f
            var yy = 0f
            var sw = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = e.rawX
                        yy = e.rawY
                        sw = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - x0
                        if (!sw && abs(dx) > slop * 2 && abs(dx) > abs(e.rawY - yy)) {
                            sw = true
                            v.parent.requestDisallowInterceptTouchEvent(true)
                        }
                        if (sw) {
                            v.translationX = dx
                            v.alpha = 1f - min(1f, abs(dx) / v.width)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (sw) {
                            if (abs(v.translationX) > v.width * 0.35f) {
                                val to = if (v.translationX > 0) v.width.toFloat() else -v.width.toFloat()
                                v.animate().translationX(to).alpha(0f).setDuration(180).withEndAction {
                                    svc.cancelNotification(n.key)
                                    list.removeView(v)
                                }.start()
                            } else {
                                v.animate().translationX(0f).alpha(1f).setDuration(200).start()
                            }
                        } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                            v.performClick()
                        }
                    }
                }
                return true
            }
        })
        return c
    }
}
