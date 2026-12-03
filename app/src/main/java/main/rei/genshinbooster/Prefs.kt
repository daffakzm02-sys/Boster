package com.rei.genshinbooster

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val PREFS_NAME = "booster_prefs"
    private fun p(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isStreamingMode(ctx: Context) = p(ctx).getBoolean("is_streaming_mode", false)
    fun setStreamingMode(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("is_streaming_mode", v).apply()

    fun isMusicMode(ctx: Context) = p(ctx).getBoolean("is_music_mode", false)
    fun setMusicMode(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("is_music_mode", v).apply()

    // getStringSet mengembalikan set milik sistem, jadi selalu disalin
    fun getWhitelist(ctx: Context): Set<String> =
        p(ctx).getStringSet("app_whitelist", emptySet())?.toSet() ?: emptySet()
    fun saveWhitelist(ctx: Context, w: Set<String>) =
        p(ctx).edit().putStringSet("app_whitelist", HashSet(w)).apply()

    // Pengaturan grafik & opsi
    fun fps(ctx: Context) = p(ctx).getInt("fps", 60)
    fun hz(ctx: Context) = p(ctx).getFloat("hz", 0f)          // 0 = belum diatur
    fun res(ctx: Context) = p(ctx).getFloat("res", 0.7f)
    fun preset(ctx: Context) = p(ctx).getInt("preset", 2)
    fun clearCache(ctx: Context) = p(ctx).getBoolean("clear_cache", true)
    fun dns(ctx: Context) = p(ctx).getBoolean("dns", true)
    fun isAutoBoost(ctx: Context) = p(ctx).getBoolean("auto_boost", false)

    fun saveSettings(
        ctx: Context, fps: Int, hz: Float, res: Float, preset: Int,
        clearCache: Boolean, dns: Boolean, autoBoost: Boolean
    ) = p(ctx).edit()
        .putInt("fps", fps).putFloat("hz", hz).putFloat("res", res).putInt("preset", preset)
        .putBoolean("clear_cache", clearCache).putBoolean("dns", dns)
        .putBoolean("auto_boost", autoBoost).apply()

    // Penyimpanan nilai asli sistem (untuk Reset)
    fun getString(ctx: Context, key: String): String? = p(ctx).getString(key, null)
    fun putString(ctx: Context, key: String, v: String) = p(ctx).edit().putString(key, v).apply()
}
