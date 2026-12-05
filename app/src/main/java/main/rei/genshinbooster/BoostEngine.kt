package com.rei.genshinbooster

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

object BoostEngine {
    const val GENSHIN = "com.miHoYo.GenshinImpact"

    // Boost dan restore tidak boleh berjalan bersamaan (tombol, Auto-Boost, Reset)
    private val lock = Any()

    /** Blocking. Panggil dari thread background. Tidak pernah melempar error. */
    fun boost(ctx: Context, gamePkg: String): String = synchronized(lock) {
        try {
            if (!ShizukuManager.checkPermission()) return@synchronized "Izin Shizuku belum ada."

            val isGenshin = gamePkg == GENSHIN
            val renderer = if (isGenshin) Prefs.renderer(ctx) else "opengl"
            val clearCache = Prefs.clearCache(ctx)
            val useDns = Prefs.dns(ctx)
            val isStreaming = Prefs.isStreamingMode(ctx)
            val isMusic = Prefs.isMusicMode(ctx)
            
            // FITUR BARU
            val freezeBloat = Prefs.freezeBloat(ctx)
            val netTweak = Prefs.netTweak(ctx)
            val thermalBypass = Prefs.thermalBypass(ctx)

            ShizukuManager.saveOriginals(ctx)
            if (clearCache) ShizukuManager.clearAllCaches()

            // Gunakan optimizeRamForGame (Zombie Killer)
            val killedCount = ShizukuManager.optimizeRamForGame(ctx, isStreaming, isMusic, gamePkg)
            
            // FITUR EKSTRA
            if (freezeBloat) ShizukuManager.freezeBloatware()
            if (netTweak) ShizukuManager.applyNetworkTweaks()
            if (thermalBypass) ShizukuManager.applyThermalBypass()

            ShizukuManager.applySystemTweaks(screenHz(ctx))
            if (useDns) ShizukuManager.enableCloudflareDns()
            ShizukuManager.boostGame(gamePkg)

            // Renderer Vulkan hanya untuk Genshin; untuk game lain, kembalikan jika sebelumnya diubah
            val rendererResult = if (isGenshin) {
                ShizukuManager.applyRendererConfig(ctx, renderer)
            } else {
                ShizukuManager.restoreRendererConfig(ctx)
                ""
            }

            var msg = "Sistem dioptimasi ($killedCount app dibekukan)."
            if (isGenshin) {
                val apiName = if (renderer == "skiavk") "Vulkan (Eksperimental)" else "OpenGL (Stabil)"
                msg += "\nRenderer: $apiName"
            }
            if (rendererResult.isNotEmpty()) msg += "\n$rendererResult"
            msg
        } catch (e: Throwable) {
            "Booster gagal: ${e.message}"
        }
    }

    /** Blocking. Mengembalikan semua setelan ke nilai asli. Tidak pernah melempar error. */
    fun restore(ctx: Context) {
        synchronized(lock) {
            try {
                if (!ShizukuManager.checkPermission()) return
                ShizukuManager.restoreOriginals(ctx)
                ShizukuManager.restoreRendererConfig(ctx)
                ShizukuManager.restoreGenshinConfig()   // membersihkan sisa edit lama (.bak), jika ada
                ShizukuManager.restoreBackgroundPermissions() // Mengembalikan izin AppOps
            } catch (e: Throwable) { }
        }
    }

    /** Refresh rate pilihan user; jika belum diatur, ikuti layar (bukan 0). */
    fun screenHz(ctx: Context): Float {
        val saved = Prefs.hz(ctx)
        if (saved > 0f) return saved
        return try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            Math.round(dm.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f).toFloat()
        } catch (e: Exception) { 60f }
    }
}