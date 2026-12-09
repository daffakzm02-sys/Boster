package com.rei.genshinbooster

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AutoBoostService : AccessibilityService() {
    private var currentGame: String? = null
    private val handler = Handler(Looper.getMainLooper())

    private val restoreRunnable = Runnable {
        val game = currentGame ?: return@Runnable
        currentGame = null
        CoroutineScope(Dispatchers.IO).launch {
            BoostEngine.restore(this@AutoBoostService)
            // Overlay tetap hidup selama proses game masih berjalan (mis. hanya pindah sebentar ke aplikasi lain)
            val pids = ShizukuManager.runCommand("pidof $game", 8_000L).trim()
            val gameAlive = pids.isNotEmpty() && pids.all { it.isDigit() || it == ' ' }
            if (!gameAlive) stopService(Intent(this@AutoBoostService, OverlayMonitor::class.java))
        }
        stopService(Intent(this@AutoBoostService, PerformanceWatchdog::class.java))
    }

    // PERBAIKAN 2: Logika di onServiceConnected dihapus agar tidak memicu reset saat service di-restart OS.
    override fun onServiceConnected() {
        super.onServiceConnected()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            
            // Abaikan UI sistem, aplikasi kita, dan Keyboard
            if (pkg == "android" || pkg == "com.android.systemui" || pkg == packageName) return
            val ime = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/') ?: ""
            if (pkg == ime) return
            // Jendela sementara di atas game (layar panggilan, dialog izin, panel Game Mode Vivo) bukan "keluar dari game"
            if (pkg in TRANSIENT_PACKAGES) return

            val games = Prefs.getGames(this)
            val isAutoBoostEnabled = Prefs.isAutoBoost(this)
            
            // JIKA YANG DIBUKA ADALAH GAME
            if (pkg in games) {
                if (isAutoBoostEnabled) {
                    handler.removeCallbacks(restoreRunnable)
                }

                if (currentGame != pkg) {
                    currentGame = if (isAutoBoostEnabled) pkg else null
                    
                    if (isAutoBoostEnabled) {
                        CoroutineScope(Dispatchers.IO).launch {
                            BoostEngine.boost(this@AutoBoostService, pkg)
                        }
                        try { 
                            ContextCompat.startForegroundService(this@AutoBoostService, Intent(this@AutoBoostService, PerformanceWatchdog::class.java))
                            val overlayIntent = Intent(this@AutoBoostService, OverlayMonitor::class.java).putExtra("GAME_PKG", pkg)
                            ContextCompat.startForegroundService(this@AutoBoostService, overlayIntent)
                        } catch (e: Exception) { }
                    }
                }
            } 
            // JIKA PINDAH KE APLIKASI LAIN
            else if (currentGame != null && isAutoBoostEnabled) {
                // PERBAIKAN 1: Hanya jalankan restore jika Auto-Boost aktif
                handler.removeCallbacks(restoreRunnable)
                handler.postDelayed(restoreRunnable, 3000)
            }
        }
    }

    override fun onInterrupt() {}

    companion object {
        private val TRANSIENT_PACKAGES = setOf(
            "com.android.incallui", "com.google.android.dialer",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            "com.vivo.gamewatch", "com.vivo.gamecube"
        )
    }
}
