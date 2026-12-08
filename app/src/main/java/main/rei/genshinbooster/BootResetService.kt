package com.rei.genshinbooster

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BootResetService : Service() {
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private val totalAttempts = 120 

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialNotif = Notif.bootRecovery(this, totalAttempts * 5)
        ServiceCompat.startForeground(
            this, Notif.ID_BOOT_RECOVERY, initialNotif, 
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )

        serviceScope.launch {
            var attempts = 0
            while (isActive && attempts < totalAttempts) {
                if (ShizukuManager.isRunning() && ShizukuManager.checkPermission()) {
                    val success = BoostEngine.restore(this@BootResetService)
                    withContext(Dispatchers.Main) {
                        if (success) {
                            Notif.alert(this@BootResetService, "Auto-Recovery Berhasil", "Sistem telah dikembalikan ke normal.")
                        } else {
                            Notif.alert(this@BootResetService, "Auto-Recovery Gagal", "Gagal mereset sistem. Silakan buka aplikasi dan reset manual.")
                        }
                        stopSelf()
                    }
                    return@launch
                }
                
                val sisaDetik = (totalAttempts - attempts) * 5
                withContext(Dispatchers.Main) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(Notif.ID_BOOT_RECOVERY, Notif.bootRecovery(this@BootResetService, sisaDetik))
                }
                
                delay(5000)
                attempts++
            }

            if (isActive) {
                withContext(Dispatchers.Main) {
                    // PERBAIKAN: Teks timeout lebih jelas
                    Notif.alert(this@BootResetService, "Auto-Recovery Timeout", "Shizuku tidak menyala atau izin belum diberikan. Buka aplikasi dan reset manual.")
                    stopSelf()
                }
            }
        }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
