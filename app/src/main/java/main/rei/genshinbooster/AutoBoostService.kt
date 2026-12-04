package com.rei.genshinbooster

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent

class AutoBoostService : AccessibilityService() {
    private var isGenshinRunning = false
    private var lastPackage = ""
    private val handler = Handler(Looper.getMainLooper())

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val packageName = event.packageName?.toString() ?: return
            
            // Abaikan UI sistem, launcher, dan aplikasi kita sendiri
            if (packageName == "android" || packageName == "com.android.systemui" || packageName == applicationContext.packageName) return
            if (packageName == lastPackage) return 
            lastPackage = packageName

            // ==========================================
            // KONDISI 1: MEMBUKA GENSHIN IMPACT
            // ==========================================
            if (packageName == BoostEngine.GENSHIN) {
                if (!isGenshinRunning) {
                    isGenshinRunning = true
                    
                    // Aktifkan Booster secara otomatis
                    val msg = BoostEngine.boost(this)
                    
                    // Tampilkan notifikasi bahwa auto-boost berjalan
                    Notif.alert(this, "Auto-Boost Aktif", msg.take(100)) // Ambil 100 karakter pertama
                    
                    startService(Intent(this, PerformanceWatchdog::class.java))
                }
            } 
            // ==========================================
            // KONDISI 2: BUKA APLIKASI LAIN (Bukan Genshin)
            // ==========================================
            else {
                // Jika sebelumnya di Genshin, kembalikan settingan normal
                if (isGenshinRunning) {
                    isGenshinRunning = false
                    
                    // KEMBALIKAN ANIMASI OS & FILE CONFIG GAME
                    BoostEngine.restore(this)
                    
                    stopService(Intent(this, PerformanceWatchdog::class.java))
                    Notif.update(this, Notif.ID_WATCHDOG, "Genshin Booster", "Sistem kembali normal.")
                }

                // Jika aplikasi yang dibuka adalah GAME LAIN (bukan Genshin)
                if (isGame(packageName)) {
                    handler.postDelayed({
                        if (lastPackage == packageName) {
                            // Hanya bersihkan cache untuk game lain
                            ShizukuManager.clearAllCaches()
                        }
                    }, 2000)
                }
            }
        }
    }

    private fun isGame(packageName: String): Boolean {
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0
        } catch (e: Exception) { false }
    }
    override fun onInterrupt() {}
}
