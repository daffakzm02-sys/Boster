package com.rei.genshinbooster

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PerformanceWatchdog : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var tier = 0
    private var refreshLocked = false

    companion object { 
        private const val WARN = 42f
        private const val CRIT = 45f
        private const val MIN_RAM = 500 
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notif.status(this, getString(R.string.app_name), "Memantau suhu dan RAM...")
        ServiceCompat.startForeground(
            this, Notif.ID_WATCHDOG, n, 
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (job?.isActive != true) job = scope.launch { loop() }
        return START_NOT_STICKY
    }

    private suspend fun loop() {
        while (currentCoroutineContext().isActive) {
            try {
                val temp = HardwareMonitor.getBatteryTemperature(this)
                val ram = HardwareMonitor.getAvailableRamMB(this)
                
                val target = when { 
                    temp >= CRIT || ram < MIN_RAM -> 2
                    temp >= WARN -> 1
                    else -> 0 
                }
                
                val newTier = when {
                    target > tier -> target
                    target < tier && temp < (if (tier == 2) CRIT else WARN) - 2f && ram >= MIN_RAM + 100 -> target
                    else -> tier
                }

                if (newTier != tier) {
                    val shizuku = ShizukuManager.checkPermission()
                    when (newTier) {
                        2 -> {
                            if (shizuku) {
                                // Turunkan beban layar ke 60Hz dan bersihkan proses latar belakang
                                ShizukuManager.runCommand("settings put system peak_refresh_rate 60.0\nsettings put system min_refresh_rate 60.0")
                                ShizukuManager.runCommand("am kill-all")
                                refreshLocked = true
                            }
                            Notif.alert(this, "Suhu/RAM kritis",
                                if (shizuku) "${temp.toInt()}°C, RAM ${ram}MB. Layar dikunci ke 60Hz & RAM dibersihkan."
                                else "${temp.toInt()}°C, RAM ${ram}MB. Turunkan grafik atau istirahat sebentar.")
                        }
                        1 -> if (newTier > tier) {
                            Notif.alert(this, "HP mulai hangat", "${temp.toInt()}°C. Pertimbangkan turunkan grafik atau istirahat.")
                        }
                        0 -> {
                            if (refreshLocked && shizuku) {
                                val hz = BoostEngine.screenHz(this)
                                ShizukuManager.runCommand("settings put system peak_refresh_rate $hz\nsettings put system min_refresh_rate $hz")
                                refreshLocked = false
                            }
                            Notif.update(this, Notif.ID_WATCHDOG, getString(R.string.app_name), "Suhu normal. Sistem kembali optimal.")
                        }
                    }
                    tier = newTier
                }
                Notif.update(this, Notif.ID_WATCHDOG, getString(R.string.app_name), "Suhu ${temp.toInt()}°C | RAM ${ram}MB | Tier $tier")
            } catch (e: CancellationException) { 
                throw e 
            } catch (e: Exception) { 
                // Abaikan error sementara agar loop tidak mati
            }
            delay(8000)
        }
    }

    override fun onDestroy() { 
        scope.cancel()
        super.onDestroy() 
    }
    
    override fun onBind(intent: Intent?): IBinder? = null
}