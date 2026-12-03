package com.rei.genshinbooster

import android.content.Context

object BoostEngine {
    const val GENSHIN = "com.miHoYo.GenshinImpact"

    /** Blocking. Panggil dari thread background. */
    fun boost(ctx: Context): String {
        val app = ctx.applicationContext
        if (!ShizukuManager.checkPermission())
            return "Shizuku belum siap (jalankan Shizuku dan beri izin)."

        ShizukuManager.saveOriginals(app)
        if (Prefs.clearCache(app)) ShizukuManager.clearAllCaches()
        val killed = ShizukuManager.killAllApps(app, Prefs.isStreamingMode(app), Prefs.isMusicMode(app))
        ShizukuManager.boostGame(GENSHIN)
        val hz = Prefs.hz(app).takeIf { it > 0f } ?: 60f
        ShizukuManager.applySystemTweaks(hz)
        if (Prefs.dns(app)) ShizukuManager.enableCloudflareDns()
        val edited = ShizukuManager.applyGenshinConfig(
            Prefs.fps(app), Prefs.preset(app), Prefs.res(app), Prefs.isStreamingMode(app)
        )

        return if (edited)
            "Boost aktif ($killed aplikasi dimatikan). Setelan grafik berlaku saat game dibuka."
        else
            "Boost aktif ($killed aplikasi dimatikan), tapi file grafik Genshin tidak ditemukan. Atur grafik manual di dalam game."
    }

    /** Blocking. Mengembalikan semua setelan ke nilai asli. */
    fun restore(ctx: Context) {
        val app = ctx.applicationContext
        if (!ShizukuManager.checkPermission()) return
        ShizukuManager.restoreGenshinConfig()
        ShizukuManager.restoreOriginals(app)
    }
}
