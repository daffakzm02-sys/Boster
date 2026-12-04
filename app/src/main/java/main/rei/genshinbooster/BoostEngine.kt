package com.rei.genshinbooster

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

object BoostEngine {
    const val GENSHIN = "com.miHoYo.GenshinImpact"

    // Boost dan restore tidak boleh berjalan bersamaan (tombol, Auto-Boost, Reset)
    private val lock = Any()

    /** Blocking. Panggil dari thread background. Tidak pernah melempar error. */
    fun boost(ctx: Context): String = synchronized(lock) {
        try {
            if (!ShizukuManager.checkPermission()) return@synchronized "Izin Shizuku belum ada."

            val renderer = Prefs.renderer(ctx)
            val clearCache = Prefs.clearCache(ctx)
            val useDns = Prefs.dns(ctx)
            val isStreaming = Prefs.isStreamingMode(ctx)
            val isMusic = Prefs.isMusicMode(ctx)

            ShizukuManager.saveOriginals(ctx)
            if (clearCache) ShizukuManager.clearAllCaches()

            val killedCount = ShizukuManager.killAllApps(ctx, isStreaming, isMusic)
            ShizukuManager.applySystemTweaks(screenHz(ctx))
            val rendererResult = ShizukuManager.applyRendererConfig(ctx, renderer)
            if (useDns) ShizukuManager.enableCloudflareDns()
            ShizukuManager.boostGame(GENSHIN)

            val apiName = if (renderer == "skiavk") "Vulkan (Eksperimental)" else "OpenGL (Stabil)"
            "Sistem dioptimasi ($killedCount app dimatikan).\nRenderer: $apiName" +
                (if (rendererResult.isNotEmpty()) "\n$rendererResult" else "")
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
