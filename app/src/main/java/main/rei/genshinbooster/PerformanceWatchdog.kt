package com.rei.genshinbooster

import android.app.Service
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Memantau suhu baterai dan RAM sebagai foreground service.
 * Hanya memberi peringatan (notifikasi); setelan grafik game tidak bisa
 * diubah saat game berjalan.
 */
class PerformanceWatchdog : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var tier = 0

    companion object {
        private const val WARN = 42f      // °C
        private const val CRIT = 45f      // °C
        private const val MIN_RAM = 500   // MB
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notif.status(this, "Genshin Booster", "Memantau suhu dan RAM...")
        ServiceCompat.startForeground(
            this, Notif.ID_WATCHDOG, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (job?.isActive != true) job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        while (currentCoroutineContext().isActive) {
            val temp = HardwareMonitor.getBatteryTemperature(this)
            val ram = HardwareMonitor.getAvailableRamMB(this)

            val target = when {
                temp >= CRIT || ram < MIN_RAM -> 2
                temp >= WARN -> 1
                else -> 0
            }
            // Histeresis: turun tier hanya jika suhu sudah turun 2°C dari ambang
            val newTier = when {
                target > tier -> target
                target < tier &&
                    temp < (if (tier == 2) CRIT else WARN) - 2f &&
                    ram >= MIN_RAM + 100 -> target
                else -> tier
            }
            if (newTier > tier) {
                if (newTier == 2) Notif.alert(this, "Suhu/RAM kritis",
                    "${temp.toInt()}°C, RAM ${ram}MB. Turunkan grafik ke Low/Medium atau istirahat sebentar.")
                else Notif.alert(this, "HP mulai hangat",
                    "${temp.toInt()}°C. Pertimbangkan menurunkan grafik atau FPS di game.")
            }
            tier = newTier

            Notif.update(this, Notif.ID_WATCHDOG, "Genshin Booster",
                "Suhu ${temp.toInt()}°C | RAM ${ram}MB")
            delay(8000)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
