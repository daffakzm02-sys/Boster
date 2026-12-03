package com.rei.genshinbooster

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.File

object HardwareMonitor {
    /** Suhu baterai dalam °C. 0 jika tidak terbaca. Dipakai watchdog (ambang 42/45°C). */
    fun getBatteryTemperature(ctx: Context): Float {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val t = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
        return if (t <= 0) 0f else t / 10f
    }

    /**
     * Suhu CPU dari thermal_zone0 (opsional, hanya untuk tampilan overlay).
     * Di banyak HP Android 10+ file ini diblokir SELinux, jadi bisa mengembalikan 0.
     */
    fun getCpuTemperature(): Float {
        return try {
            val raw = File("/sys/class/thermal/thermal_zone0/temp").readText().trim().toFloat()
            when {
                raw >= 1000f -> raw / 1000f   // milidegree
                raw >= 200f -> raw / 10f      // persepuluh derajat
                else -> raw
            }.takeIf { it in 1f..150f } ?: 0f
        } catch (e: Exception) { 0f }
    }

    /** RAM tersedia (MB) dari /proc/meminfo, cadangan ActivityManager. */
    fun getAvailableRamMB(ctx: Context): Long {
        try {
            File("/proc/meminfo").useLines { seq ->
                val l = seq.firstOrNull { it.startsWith("MemAvailable:") }
                val kb = l?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull()
                if (kb != null) return kb / 1024
            }
        } catch (_: Exception) { }
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem / (1024 * 1024)
    }
}
