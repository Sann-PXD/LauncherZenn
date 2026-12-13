package app.ringan.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

// Layanan aksesibilitas kosong: hanya untuk menjalankan aksi sistem (screenshot, dll)
class ZennAccess : AccessibilityService() {

    companion object {
        var inst: ZennAccess? = null
    }

    override fun onServiceConnected() {
        inst = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        inst = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}
}
