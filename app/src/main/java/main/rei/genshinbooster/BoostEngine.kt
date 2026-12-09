package com.rei.genshinbooster

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

object BoostEngine {
    const val GENSHIN = "com.miHoYo.GenshinImpact"
    private val lock = Any()

    fun boost(ctx: Context, gamePkg: String): String = synchronized(lock) {
        try {
            if (!ShizukuManager.checkPermission()) return@synchronized "Izin Shizuku belum ada."

            val isGenshin = gamePkg == GENSHIN
            val renderer = if (isGenshin) Prefs.getGameProfileRenderer(ctx, gamePkg).ifEmpty { Prefs.renderer(ctx) } else ""
            
            val profileHz = Prefs.getGameProfileHz(ctx, gamePkg)
            val hz = profileHz.takeIf { it > 0f } ?: Prefs.hz(ctx).takeIf { it > 0f } ?: screenHz(ctx)

            val clearCache = Prefs.clearCache(ctx)
            val useDns = Prefs.dns(ctx)
            val isStreaming = Prefs.isStreamingMode(ctx)
            val isMusic = Prefs.isMusicMode(ctx)
            
            val freezeBloat = Prefs.freezeBloat(ctx)
            val thermalBypass = Prefs.thermalBypass(ctx)

            ShizukuManager.saveOriginals(ctx)
            ShizukuManager.optimizeSelf(ctx)
            
            Prefs.setBoosted(ctx, true)
            Prefs.setLastBoostedGame(ctx, gamePkg)
            Prefs.putString(ctx, "boost_mode", "boost")

            if (clearCache) ShizukuManager.clearAllCaches()
            val killedCount = ShizukuManager.optimizeRamForGame(ctx, isStreaming, isMusic, gamePkg)
            
            if (freezeBloat) ShizukuManager.freezeBloatware(ctx)
            if (thermalBypass) ShizukuManager.applyThermalBypass()

            ShizukuManager.applySystemTweaks(hz)
            if (useDns) ShizukuManager.enableCloudflareDns()
            ShizukuManager.boostGame(gamePkg)

            val rendererResult = if (isGenshin) {
                ShizukuManager.applyRendererConfig(ctx, renderer)
            } else {
                ShizukuManager.restoreRendererConfig(ctx)
                ""
            }

            var msg = "Sistem dioptimasi ($killedCount app dimatikan)."
            if (isGenshin) {
                val apiName = if (renderer == "skiavk") "Vulkan (Eksperimental)" else "OpenGL (Default)"
                msg += "\nRenderer: $apiName | Hz: ${hz.toInt()}"
            }
            if (rendererResult.isNotEmpty()) msg += "\n$rendererResult"
            msg
        } catch (e: Throwable) {
            "Booster gagal: ${e.message}"
        }
    }

    fun restore(ctx: Context): Boolean = synchronized(lock) {
        try {
            if (!ShizukuManager.checkPermission()) {
                false
            } else {
                val lastGame = Prefs.getLastBoostedGame(ctx)
                if (!lastGame.isNullOrEmpty()) {
                    ShizukuManager.revertGameBoost(lastGame)
                }
                val settingsOk = ShizukuManager.restoreOriginals(ctx)
                ShizukuManager.restoreRendererConfig(ctx)
                val appsOk = ShizukuManager.restoreBackgroundPermissions(ctx)
                val ok = settingsOk && appsOk
                if (ok) Prefs.setLastBoostedGame(ctx, "")
                Prefs.setBoosted(ctx, !ok)
                if (ok) Prefs.putString(ctx, "boost_mode", "hemat")
                ok
            }
        } catch (e: Throwable) { 
            false 
        }
    }

    /**
     * Dipakai tab mode di panel overlay.
     * "hemat" = kembali normal, "seimbang" = boost ringan (aplikasi lain tidak dimatikan), selain itu = boost penuh.
     */
    fun applyMode(ctx: Context, gamePkg: String, mode: String): String {
        return when (mode) {
            "hemat" ->
                if (restore(ctx)) "Mode Normal: pengaturan dikembalikan."
                else "Gagal mengembalikan ke normal. Cek Shizuku lalu coba lagi."
            "seimbang" -> synchronized(lock) {
                try {
                    if (!ShizukuManager.checkPermission()) return@synchronized "Izin Shizuku belum ada."
                    // Dari mode BOOST: pulihkan dulu aplikasi yang sudah dimatikan/dibatasi
                    if (Prefs.getString(ctx, "boost_mode") == "boost") restore(ctx)
                    ShizukuManager.saveOriginals(ctx)
                    Prefs.setBoosted(ctx, true)
                    Prefs.setLastBoostedGame(ctx, gamePkg)
                    val hz = Prefs.getGameProfileHz(ctx, gamePkg).takeIf { it > 0f } ?: screenHz(ctx)
                    ShizukuManager.boostGame(gamePkg)
                    ShizukuManager.applySystemTweaks(hz)
                    Prefs.putString(ctx, "boost_mode", "seimbang")
                    "Mode Seimbang: prioritas game aktif, aplikasi lain tidak dimatikan."
                } catch (e: Throwable) {
                    "Mode Seimbang gagal: ${e.message}"
                }
            }
            else -> boost(ctx, gamePkg)
        }
    }

    fun screenHz(ctx: Context): Float {
        val saved = Prefs.hz(ctx)
        if (saved > 0f) return saved
        return try {
            val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            Math.round(dm.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f).toFloat()
        } catch (e: Exception) { 60f }
    }
}
