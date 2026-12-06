package com.rei.genshinbooster

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.system.exitProcess

class BoosterApp : Application() {

    private fun isCrashProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName() 
        } else {
            val pid = Process.myPid()
            val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
        return processName != null && processName.endsWith(":crash")
    }

    override fun onCreate() {
        super.onCreate()

        // Penjaga agar CrashActivity tidak memicu handler ini lagi
        if (isCrashProcess()) return

        // Emergency Recovery
        if (Prefs.isBoosted(this)) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    // Tunggu Shizuku siap maksimal 10 detik (20 * 500ms)
                    var attempts = 0
                    while (!ShizukuManager.isRunning() && attempts < 20) {
                        Thread.sleep(500)
                        attempts++
                    }

                    if (ShizukuManager.checkPermission()) {
                        BoostEngine.restore(this@BoosterApp)
                    }
                } catch (e: Throwable) { }
            }
        }

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            val intent = Intent(this, CrashActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("trace", throwable.stackTraceToString().take(8000))
            }
            startActivity(intent)
            
            // PERBAIKAN: Mengganti '_' dengan 'e' agar kompatibel dengan Kotlin 1.9.24
            try { Thread.sleep(500) } catch (e: InterruptedException) {}
            
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }
}