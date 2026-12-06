package com.rei.genshinbooster

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val PREFS_NAME = "booster_prefs"
    private const val KEY_STREAMING = "is_streaming_mode"
    private const val KEY_MUSIC = "is_music_mode"
    private const val KEY_WHITELIST = "app_whitelist"
    private const val KEY_FPS = "set_fps"
    private const val KEY_HZ = "set_hz"
    private const val KEY_RES = "set_res"
    private const val KEY_PRESET = "set_preset"
    private const val KEY_CLEAR_CACHE = "set_clear_cache"
    private const val KEY_DNS = "set_dns"
    private const val KEY_AUTO = "set_auto"
    private const val KEY_RENDERER = "set_renderer"
    private const val KEY_FREEZE_BLOAT = "set_freeze_bloat"
    private const val KEY_THERMAL_BYPASS = "set_thermal_bypass"
    private const val KEY_IS_BOOSTED = "is_boosted"
    private const val KEY_LAST_BOOSTED_GAME = "last_boosted_game"

    private fun sp(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getString(ctx: Context, key: String): String? = sp(ctx).getString(key, null)
    fun putString(ctx: Context, key: String, value: String) = sp(ctx).edit().putString(key, value).apply()

    fun isStreamingMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_STREAMING, false)
    fun setStreamingMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_STREAMING, v).apply()

    fun isMusicMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_MUSIC, false)
    fun setMusicMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_MUSIC, v).apply()

    fun getWhitelist(ctx: Context): Set<String> =
        sp(ctx).getStringSet(KEY_WHITELIST, emptySet())?.toSet() ?: emptySet()
    fun saveWhitelist(ctx: Context, whitelist: Set<String>) =
        sp(ctx).edit().putStringSet(KEY_WHITELIST, HashSet(whitelist)).apply()

    fun fps(ctx: Context): Int = sp(ctx).getInt(KEY_FPS, 60)
    fun hz(ctx: Context): Float = sp(ctx).getFloat(KEY_HZ, 0f)
    fun res(ctx: Context): Float = sp(ctx).getFloat(KEY_RES, 0.7f)
    fun preset(ctx: Context): Int = sp(ctx).getInt(KEY_PRESET, 2)
    
    fun clearCache(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_CLEAR_CACHE, true)
    fun setClearCache(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_CLEAR_CACHE, v).apply()

    fun dns(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_DNS, true)
    fun setDns(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_DNS, v).apply()

    fun isAutoBoost(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_AUTO, false)
    fun setAutoBoost(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_AUTO, v).apply()

    fun renderer(ctx: Context): String = sp(ctx).getString(KEY_RENDERER, "") ?: ""

    fun freezeBloat(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_FREEZE_BLOAT, false)
    fun setFreezeBloat(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_FREEZE_BLOAT, v).apply()

    fun thermalBypass(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_THERMAL_BYPASS, false)
    fun setThermalBypass(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_THERMAL_BYPASS, v).apply()

    fun isBoosted(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_IS_BOOSTED, false)
    fun setBoosted(ctx: Context, boosted: Boolean) = sp(ctx).edit().putBoolean(KEY_IS_BOOSTED, boosted).apply()

    fun getLastBoostedGame(ctx: Context): String? = sp(ctx).getString(KEY_LAST_BOOSTED_GAME, null)
    fun setLastBoostedGame(ctx: Context, pkg: String) = sp(ctx).edit().putString(KEY_LAST_BOOSTED_GAME, pkg).apply()

    fun saveSettings(
        ctx: Context, hz: Float, clearCache: Boolean, dns: Boolean, auto: Boolean, renderer: String,
        freezeBloat: Boolean, thermalBypass: Boolean
    ) = saveSettings(ctx, fps(ctx), hz, res(ctx), preset(ctx), clearCache, dns, auto, renderer, freezeBloat, thermalBypass)

    fun saveSettings(
        ctx: Context, fps: Int, hz: Float, res: Float, preset: Int,
        clearCache: Boolean, dns: Boolean, auto: Boolean, renderer: String,
        freezeBloat: Boolean, thermalBypass: Boolean
    ) {
        sp(ctx).edit()
            .putInt(KEY_FPS, fps).putFloat(KEY_HZ, hz).putFloat(KEY_RES, res).putInt(KEY_PRESET, preset)
            .putBoolean(KEY_CLEAR_CACHE, clearCache).putBoolean(KEY_DNS, dns)
            .putBoolean(KEY_AUTO, auto).putString(KEY_RENDERER, renderer)
            .putBoolean(KEY_FREEZE_BLOAT, freezeBloat)
            .putBoolean(KEY_THERMAL_BYPASS, thermalBypass)
            .apply()
    }

    fun getGames(ctx: Context): List<String> =
        (getString(ctx, "games") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }

    fun saveGames(ctx: Context, games: List<String>) =
        putString(ctx, "games", games.distinct().joinToString(","))

    fun selectedGame(ctx: Context): String {
        val games = getGames(ctx)
        val sel = getString(ctx, "selected_game")
        return if (sel != null && sel in games) sel else games.firstOrNull() ?: ""
    }

    fun setSelectedGame(ctx: Context, pkg: String) = putString(ctx, "selected_game", pkg)
}