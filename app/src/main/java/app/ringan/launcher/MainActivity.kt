package app.ringan.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    class App(val label: String, val pkg: String, val cls: String)

    private var apps: List<App> = emptyList()
    private lateinit var grid: GridView
    private val adapter = Adapter()
    private val cache = LruCache<String, Drawable>(120)

    // Muat ulang daftar app kalau ada yang dipasang/dihapus
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = muat()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        grid = GridView(this).apply {
            numColumns = 4
            verticalSpacing = dp(14)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            selector = ColorDrawable(Color.TRANSPARENT)
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(dp(8), dp(48), dp(8), dp(24))
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> buka(apps[pos]) }
            // Sesuaikan padding dengan status bar & navigation bar
            setOnApplyWindowInsetsListener { v, ins ->
                v.setPadding(
                    dp(8),
                    ins.systemWindowInsetTop + dp(16),
                    dp(8),
                    ins.systemWindowInsetBottom + dp(16)
                )
                ins
            }
        }
        setContentView(grid)

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, f, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, f)
        }
        muat()
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    // Launcher tidak keluar saat tombol back ditekan
    override fun onBackPressed() {}

    private fun muat() {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        apps = packageManager.queryIntentActivities(i, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map {
                App(
                    it.loadLabel(packageManager).toString(),
                    it.activityInfo.packageName,
                    it.activityInfo.name
                )
            }
            .sortedBy { it.label.lowercase() }
        cache.evictAll()
        adapter.notifyDataSetChanged()
    }

    private fun buka(a: App) {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(a.pkg, a.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(i)
        } catch (e: ActivityNotFoundException) {
            muat()
        }
    }

    // Ikon dimuat saat dibutuhkan lalu di-cache supaya hemat RAM & CPU
    private fun ikon(a: App): Drawable {
        val key = a.pkg + "/" + a.cls
        cache.get(key)?.let { return it }
        val d = try {
            packageManager.getActivityIcon(ComponentName(a.pkg, a.cls))
        } catch (e: Exception) {
            packageManager.defaultActivityIcon
        }
        cache.put(key, d)
        return d
    }

    private fun baris(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, dp(4), 0, dp(4))
        addView(ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        })
        addView(TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding(dp(2), 0, dp(2), 0)
            setShadowLayer(4f, 0f, 1f, 0x99000000.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        })
    }

    inner class Adapter : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val a = apps[position]
            val row = (convertView as? LinearLayout) ?: baris()
            (row.getChildAt(0) as ImageView).setImageDrawable(ikon(a))
            (row.getChildAt(1) as TextView).text = a.label
            return row
        }
    }
}
