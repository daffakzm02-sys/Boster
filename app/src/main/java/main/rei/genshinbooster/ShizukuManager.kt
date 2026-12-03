package com.rei.genshinbooster

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {
    private const val GENSHIN_DIR = "/sdcard/Android/data/com.miHoYo.GenshinImpact/files"

    // Pengaturan sistem yang diubah booster -> nilai aslinya disimpan lalu dipulihkan saat Reset
    private val SETTINGS = listOf(
        "system" to "peak_refresh_rate",
        "system" to "min_refresh_rate",
        "global" to "window_animation_scale",
        "global" to "transition_animation_scale",
        "global" to "animator_duration_scale",
        "global" to "private_dns_mode",
        "global" to "private_dns_specifier"
    )

    // Shizuku.newProcess bersifat private di API 13.x, jadi dipanggil lewat reflection
    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
    }

    fun isRunning(): Boolean = try { Shizuku.pingBinder() } catch (e: Throwable) { false }

    fun checkPermission(): Boolean = try {
        isRunning() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    fun requestPermission(requestCode: Int) { Shizuku.requestPermission(requestCode) }

    /** Blocking. Panggil dari thread background, jangan dari main thread. */
    fun runCommand(command: String): String {
        if (!checkPermission()) return "Error: izin Shizuku belum diberikan."
        return try {
            val p = newProcessMethod.invoke(
                null, arrayOf("sh", "-c", "{ $command\n} 2>&1"), null, null
            ) as Process
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor()
            out
        } catch (e: Throwable) { "Error: ${e.message}" }
    }

    private fun lines(s: String) = s.lines().map { it.trim() }.filter { it.isNotEmpty() }

    // ---------- Simpan / pulihkan pengaturan asli ----------

    fun saveOriginals(ctx: Context) {
        if (Prefs.getString(ctx, "orig_saved") == "1") return
        for ((ns, key) in SETTINGS) {
            val v = runCommand("settings get $ns $key").trim()
            val ok = !v.startsWith("Error") && !v.contains("Exception")
            Prefs.putString(ctx, "orig_${ns}_$key", if (ok) v else "")
        }
        Prefs.putString(ctx, "orig_saved", "1")
    }

    fun restoreOriginals(ctx: Context) {
        if (Prefs.getString(ctx, "orig_saved") != "1") return
        val cmds = StringBuilder()
        for ((ns, key) in SETTINGS) {
            val v = Prefs.getString(ctx, "orig_${ns}_$key") ?: ""
            if (v.isEmpty()) continue
            if (v == "null") cmds.append("settings delete $ns $key\n")
            else cmds.append("settings put $ns $key '$v'\n")
        }
        runCommand(cmds.toString())
        Prefs.putString(ctx, "orig_saved", "0")
    }

    // ---------- Pembersihan ----------

    fun clearAllCaches() {
        runCommand("pm trim-caches 999G")
    }

    /** Force-stop semua aplikasi pihak ketiga kecuali yang dilindungi. Mengembalikan jumlah yang dimatikan. */
    fun killAllApps(ctx: Context, isStreaming: Boolean, isMusic: Boolean): Int {
        val protectedApps = mutableSetOf(
            ctx.packageName, "moe.shizuku.privileged.api", BoostEngine.GENSHIN,
            "com.google.android.gms", "com.android.systemui", "com.android.settings",
            "com.android.phone", "com.android.bluetooth"
        )
        if (isStreaming) protectedApps.addAll(listOf(
            "com.zhiliaoapp.musically", "com.google.android.youtube",
            "com.facebook.katana", "tv.twitch.android.app"))
        if (isMusic) protectedApps.addAll(listOf(
            "com.spotify.music", "com.google.android.apps.youtube.music",
            "com.joox", "com.apple.android.music", "com.amazon.mp3"))
        protectedApps.addAll(Prefs.getWhitelist(ctx))

        // Keyboard aktif dan launcher tidak boleh dimatikan
        val ime = runCommand("settings get secure default_input_method").substringBefore('/').trim()
        if (ime.contains('.')) protectedApps.add(ime)
        val home = ctx.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName
        if (home != null) protectedApps.add(home)

        val targets = lines(runCommand("pm list packages -3"))
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .filter { it !in protectedApps }

        if (targets.isNotEmpty()) {
            runCommand(targets.joinToString("\n") { "am force-stop $it" })
        }
        return targets.size
    }

    // ---------- Optimasi game & sistem ----------

    fun boostGame(pkg: String) {
        runCommand(
            "cmd game mode performance $pkg\n" +
            "am set-standby-bucket $pkg active\n" +
            "cmd deviceidle whitelist +$pkg"
        )
    }

    fun applySystemTweaks(hz: Float) {
        runCommand(
            "settings put global window_animation_scale 0.0\n" +
            "settings put global transition_animation_scale 0.0\n" +
            "settings put global animator_duration_scale 0.0\n" +
            "settings put system peak_refresh_rate $hz\n" +
            "settings put system min_refresh_rate $hz"
        )
    }

    fun enableCloudflareDns() {
        runCommand(
            "settings put global private_dns_mode hostname\n" +
            "settings put global private_dns_specifier 1dot1dot1dot1.cloudflare-dns.com"
        )
    }

    // ---------- Config grafik Genshin ----------

    private fun findGenshinFiles(suffix: String): List<String> =
        lines(runCommand("ls $GENSHIN_DIR/*/graphicsSetting.ini$suffix 2>/dev/null"))
            .filter { it.startsWith("/") }

    /** true jika file graphicsSetting.ini ditemukan dan diedit. File asli dibackup sebagai .bak */
    fun applyGenshinConfig(fps: Int, preset: Int, res: Float, isStreaming: Boolean): Boolean {
        val files = findGenshinFiles("")
        if (files.isEmpty()) return false

        val finalFps = if (isStreaming) 45 else fps
        val finalRes = if (isStreaming) 0.6f else res
        val finalPreset = if (isStreaming) 1 else preset

        val cmds = StringBuilder()
        for (f in files) {
            cmds.append("[ -f '$f.bak' ] || cp '$f' '$f.bak'\n")
            cmds.append(
                "sed -i 's/preset=[0-9]*/preset=$finalPreset/g;" +
                "s/fps=[0-9]*/fps=$finalFps/g;" +
                "s/renderResolution=[0-9.]*/renderResolution=$finalRes/g;" +
                "s/motionBlur=[0-9]*/motionBlur=0/g' '$f'\n"
            )
        }
        runCommand(cmds.toString())
        return true
    }

    fun restoreGenshinConfig() {
        val backups = findGenshinFiles(".bak")
        if (backups.isEmpty()) return
        runCommand(backups.joinToString("\n") {
            "cp '$it' '${it.removeSuffix(".bak")}' && rm '$it'"
        })
    }

    // TAMBAHAN: Fungsi khusus untuk Watchdog agar tidak perlu nulis ulang sed
    fun changeGenshinFps(newFps: Int) {
        val files = findGenshinFiles("")
        if (files.isEmpty()) return
        val cmds = StringBuilder()
        for (f in files) {
            cmds.append("sed -i 's/fps=[0-9]*/fps=$newFps/g' '$f'\n")
        }
        runCommand(cmds.toString())
    }
}