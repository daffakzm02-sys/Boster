package com.rei.genshinbooster

import android.content.Context

object BoostEngine {
    const val GENSHIN = "com.miHoYo.GenshinImpact"

    fun boost(ctx: Context): String {
        if (!ShizukuManager.checkPermission()) return "Izin Shizuku belum ada."

        val fps = Prefs.fps(ctx)
        val hz = Prefs.hz(ctx)
        val preset = Prefs.preset(ctx)
        val res = Prefs.res(ctx)
        val clearCache = Prefs.clearCache(ctx)
        val useDns = Prefs.dns(ctx)
        val isStreaming = Prefs.isStreamingMode(ctx)
        val isMusic = Prefs.isMusicMode(ctx)

        ShizukuManager.saveOriginals(ctx)
        
        if (clearCache) {
            ShizukuManager.clearAllCaches()
        }

        val killedCount = ShizukuManager.killAllApps(ctx, isStreaming, isMusic)

        ShizukuManager.applySystemTweaks(hz)
        if (useDns) ShizukuManager.enableCloudflareDns()
        
        ShizukuManager.boostGame(GENSHIN)

        // Fungsi ini sekarang mengembalikan String
        val configResult = ShizukuManager.applyGenshinConfig(fps, preset, res, isStreaming)

        return "Booster Sistem Aktif ($killedCount app dimatikan).\n\n$configResult"
    }

    fun restore(ctx: Context) {
        if (!ShizukuManager.checkPermission()) return
        ShizukuManager.restoreGenshinConfig()
        ShizukuManager.restoreOriginals(ctx)
    }
}