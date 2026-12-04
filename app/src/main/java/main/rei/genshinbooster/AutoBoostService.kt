package com.rei.genshinbooster

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    private var isGenshinRunning = false
    private var lastPackage = ""
    private var lastCacheClear = 0L

    // Reset ditunda 3 detik supaya keyboard/dialog sebentar tidak dianggap keluar dari game
    private val resetRunnable = Runnable {
        isGenshinRunning = false
        stopService(Intent(this, PerformanceWatchdog::class.java))
        scope.launch {
            BoostEngine.restore(applicationContext)
            Notif.alert(applicationContext, "Auto-Boost selesai", "Sistem kembali normal.")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isGenshinRunning = false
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
            if (!isGenshinRunning) {
                isGenshinRunning = true
                try {
                    ContextCompat.startForegroundService(this, Intent(this, PerformanceWatchdog::class.java))
                } catch (e: Exception) { }
                // Perintah Shizuku bersifat blocking, jadi jangan dijalankan di main thread
                scope.launch {
                    val msg = BoostEngine.boost(applicationContext)
                    Notif.alert(applicationContext, "Auto-Boost Aktif", msg)
                }
            }
        } else if (isGenshinRunning) {
            handler.postDelayed(resetRunnable, 3000)
        } else if (Prefs.clearCache(this) && isGame(pkg)) {
            handler.postDelayed({
                val now = SystemClock.elapsedRealtime()
                // Maksimal sekali per 10 menit agar game tidak stutter karena cache terus dihapus
                if (lastPackage == pkg && now - lastCacheClear > 10 * 60 * 1000L) {
                    lastCacheClear = now
                    scope.launch { ShizukuManager.clearAllCaches() }
                }
            }, 2000)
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

    private fun isGame(packageName: String): Boolean {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            @Suppress("DEPRECATION")
            (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0 ||
                info.category == ApplicationInfo.CATEGORY_GAME
        } catch (e: Exception) { false }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        super.onDestroy()
    }
}
