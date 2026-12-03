package com.rei.genshinbooster

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AutoBoostService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var genshinActive = false
    private var lastPackage = ""

    // Reset ditunda 3 detik supaya keyboard/dialog sebentar tidak dianggap keluar dari game
    private val resetRunnable = Runnable {
        genshinActive = false
        stopService(Intent(this, PerformanceWatchdog::class.java))
        scope.launch { BoostEngine.restore(applicationContext) }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        genshinActive = false
        lastPackage = ""
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg in ignoredPackages()) return
        if (pkg == lastPackage) return
        lastPackage = pkg
        if (!Prefs.isAutoBoost(this)) return

        if (pkg == BoostEngine.GENSHIN) {
            handler.removeCallbacks(resetRunnable)
            if (!genshinActive) {
                genshinActive = true
                try {
                    ContextCompat.startForegroundService(this, Intent(this, PerformanceWatchdog::class.java))
                } catch (_: Exception) { }
                scope.launch { BoostEngine.boost(applicationContext) }
            }
        } else if (genshinActive) {
            handler.postDelayed(resetRunnable, 3000)
        }
    }

    private fun ignoredPackages(): Set<String> {
        val s = mutableSetOf(
            "android", "com.android.systemui", packageName,
            "com.google.android.permissioncontroller", "com.android.permissioncontroller"
        )
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')?.let { s.add(it) }
        packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName?.let { s.add(it) }
        return s
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }
}
