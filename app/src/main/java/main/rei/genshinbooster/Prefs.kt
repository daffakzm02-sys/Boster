package com.rei.genshinbooster

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val PREFS_NAME = "booster_prefs"
    private const val KEY_STREAMING = "is_streaming_mode"
    private const val KEY_MUSIC = "is_music_mode"
    private const val KEY_WHITELIST = "app_whitelist"
    private const val KEY_HZ = "set_hz"
    private const val KEY_CLEAR_CACHE = "set_clear_cache"
    private const val KEY_DNS = "set_dns"
    private const val KEY_AUTO = "set_auto"
    private const val KEY_RENDERER = "set_renderer"
    private const val KEY_FREEZE_BLOAT = "set_freeze_bloat"
    private const val KEY_THERMAL_BYPASS = "set_thermal_bypass"
    private const val KEY_IS_BOOSTED = "is_boosted"
    private const val KEY_LAST_BOOSTED_GAME = "last_boosted_game"
    private const val KEY_BUBBLE_OPACITY = "bubble_opacity"
    private const val KEY_SWIPE_DIR = "swipe_direction"

    private fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getString(ctx: Context, key: String): String? = sp(ctx).getString(key, null)
    fun putString(ctx: Context, key: String, value: String) = sp(ctx).edit().putString(key, value).apply()

    fun isStreamingMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_STREAMING, false)
    fun setStreamingMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_STREAMING, v).apply()

    fun isMusicMode(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_MUSIC, false)
    fun setMusicMode(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_MUSIC, v).apply()

    fun getWhitelist(ctx: Context): Set<String> = sp(ctx).getStringSet(KEY_WHITELIST, emptySet())?.toSet() ?: emptySet()
    fun saveWhitelist(ctx: Context, whitelist: Set<String>) = sp(ctx).edit().putStringSet(KEY_WHITELIST, HashSet(whitelist)).apply()

    fun hz(ctx: Context): Float = sp(ctx).getFloat(KEY_HZ, 0f)
    
    // PERBAIKAN: Default clear cache & DNS jadi false agar boost pertama instan
    fun clearCache(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_CLEAR_CACHE, false)
    fun setClearCache(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean(KEY_CLEAR_CACHE, v).apply()
    
    fun dns(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_DNS, false)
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

    fun getBubbleOpacity(ctx: Context): Float = sp(ctx).getFloat(KEY_BUBBLE_OPACITY, 0.8f)
    fun setBubbleOpacity(ctx: Context, v: Float) = sp(ctx).edit().putFloat(KEY_BUBBLE_OPACITY, v).apply()
    fun getSwipeDirection(ctx: Context): String = sp(ctx).getString(KEY_SWIPE_DIR, "right") ?: "right"
    fun setSwipeDirection(ctx: Context, dir: String) = sp(ctx).edit().putString(KEY_SWIPE_DIR, dir).apply()

    fun saveSettings(ctx: Context, hz: Float, clearCache: Boolean, dns: Boolean, auto: Boolean, renderer: String) {
        sp(ctx).edit()
            .putFloat(KEY_HZ, hz).putBoolean(KEY_CLEAR_CACHE, clearCache)
            .putBoolean(KEY_DNS, dns).putBoolean(KEY_AUTO, auto).putString(KEY_RENDERER, renderer).apply()
    }

    fun saveGameProfile(ctx: Context, pkg: String, hz: Float, renderer: String) {
        sp(ctx).edit().putFloat("${pkg}_hz", hz).putString("${pkg}_renderer", renderer).apply()
    }
    fun getGameProfileHz(ctx: Context, pkg: String): Float = sp(ctx).getFloat("${pkg}_hz", 0f)
    fun getGameProfileRenderer(ctx: Context, pkg: String): String = sp(ctx).getString("${pkg}_renderer", "") ?: ""

    fun getGames(ctx: Context): List<String> = (getString(ctx, "games") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
    fun saveGames(ctx: Context, games: List<String>) = putString(ctx, "games", games.distinct().joinToString(","))

    fun selectedGame(ctx: Context): String {
        val games = getGames(ctx)
        val sel = getString(ctx, "selected_game")
        return if (sel != null && sel in games) sel else games.firstOrNull() ?: ""
    }
    fun setSelectedGame(ctx: Context, pkg: String) = putString(ctx, "selected_game", pkg)
}