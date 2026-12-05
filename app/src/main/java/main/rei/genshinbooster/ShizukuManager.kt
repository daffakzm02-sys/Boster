package com.rei.genshinbooster

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {
    private const val BASE_DIR = "/storage/emulated/0/Android/data/com.miHoYo.GenshinImpact/files"

    private val SETTINGS = listOf(
        "system" to "peak_refresh_rate", "system" to "min_refresh_rate",
        "global" to "window_animation_scale", "global" to "transition_animation_scale",
        "global" to "animator_duration_scale", "global" to "private_dns_mode",
        "global" to "private_dns_specifier"
    )

    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
    }

    fun isRunning(): Boolean = try { Shizuku.pingBinder() } catch (e: Throwable) { false }

    fun checkPermission(): Boolean = try {
        isRunning() && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) { false }

    fun requestPermission(requestCode: Int) { Shizuku.requestPermission(requestCode) }

    /** Blocking. Panggil dari thread background. Dihentikan jika melewati [timeoutMs]. */
    fun runCommand(command: String, timeoutMs: Long = 30_000L): String {
        if (!checkPermission()) return "Error: izin Shizuku belum diberikan."
        return try {
            val p = newProcessMethod.invoke(
                null, arrayOf("sh", "-c", "{ $command\n} 2>&1"), null, null
            ) as Process
            val sb = StringBuffer()
            val reader = Thread {
                try { p.inputStream.bufferedReader().use { sb.append(it.readText()) } } catch (e: Exception) { }
            }
            reader.start()
            reader.join(timeoutMs)
            if (reader.isAlive) {
                try { p.destroy() } catch (e: Throwable) { }
                reader.interrupt()
                return sb.toString() + "\nError: perintah melewati batas waktu"
            }
            p.waitFor()
            sb.toString()
        } catch (e: Throwable) { "Error: ${e.message}" }
    }

    private fun lines(s: String) = s.lines().map { it.trim() }.filter { it.isNotEmpty() }

    // --- Simpan / pulihkan pengaturan asli ---
    fun saveOriginals(ctx: Context) {
        if (Prefs.getString(ctx, "orig_saved") == "1") return
        for ((ns, key) in SETTINGS) {
            val v = runCommand("settings get $ns $key").trim()
            Prefs.putString(ctx, "orig_${ns}_$key", if (!v.startsWith("Error") && !v.contains("Exception")) v else "")
        }
        Prefs.putString(ctx, "orig_saved", "1")
    }

    fun restoreOriginals(ctx: Context) {
        if (Prefs.getString(ctx, "orig_saved") != "1") return
        val cmds = StringBuilder()
        for ((ns, key) in SETTINGS) {
            val v = Prefs.getString(ctx, "orig_${ns}_$key") ?: ""
            if (v.isEmpty()) continue
            if (v == "null") cmds.append("settings delete $ns $key\n") else cmds.append("settings put $ns $key '$v'\n")
        }
        runCommand(cmds.toString())
        Prefs.putString(ctx, "orig_saved", "0")
    }

    // --- Pembersihan ---
    fun clearAllCaches() { runCommand("pm trim-caches 999G", 90_000L) }

    fun killAllApps(ctx: Context, isStreaming: Boolean, isMusic: Boolean, gamePkg: String): Int {
        val protectedApps = mutableSetOf(
            ctx.packageName, "moe.shizuku.privileged.api", gamePkg,
            "com.google.android.gms", "com.android.systemui", "com.android.settings",
            "com.android.phone", "com.android.bluetooth"
        )
        if (isStreaming) protectedApps.addAll(listOf("com.zhiliaoapp.musically", "com.google.android.youtube", "com.facebook.katana", "tv.twitch.android.app"))
        if (isMusic) protectedApps.addAll(listOf("com.spotify.music", "com.google.android.apps.youtube.music", "com.joox", "com.apple.android.music", "com.amazon.mp3"))
        protectedApps.addAll(Prefs.getWhitelist(ctx))

        val ime = runCommand("settings get secure default_input_method").substringBefore('/').trim()
        if (ime.contains('.')) protectedApps.add(ime)
        val home = ctx.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName
        if (home != null) protectedApps.add(home)

        val targets = lines(runCommand("pm list packages -3"))
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .filter { it !in protectedApps }
        if (targets.isNotEmpty()) runCommand(targets.joinToString("\n") { "am force-stop $it" }, 90_000L)
        return targets.size
    }

    // --- Optimasi game & sistem ---
    fun boostGame(pkg: String) {
        runCommand("cmd game mode performance $pkg\nam set-standby-bucket $pkg active\ncmd deviceidle whitelist +$pkg")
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
        runCommand("settings put global private_dns_mode hostname\nsettings put global private_dns_specifier 1dot1dot1dot1.cloudflare-dns.com")
    }

    // --- Config grafik Genshin (graphicsSetting.ini) ---
    private fun findGenshinFiles(suffix: String): List<String> {
        val folders = lines(runCommand("ls -1 $BASE_DIR 2>/dev/null"))
        val files = mutableListOf<String>()
        for (folder in folders) {
            val filePath = "$BASE_DIR/$folder/graphicsSetting.ini$suffix"
            if (runCommand("[ -f '$filePath' ] && echo 'ADA'").contains("ADA")) files.add(filePath)
        }
        return files
    }

    fun applyGenshinConfig(fps: Int, preset: Int, res: Float, isStreaming: Boolean): String {
        val files = findGenshinFiles("")
        if (files.isEmpty()) {
            val base = runCommand("ls $BASE_DIR").trim()
            return when {
                base.contains("Permission denied") ->
                    "Gagal: akses ke folder data Genshin ditolak."
                base.isEmpty() || base.contains("No such file") ->
                    "Gagal: folder data Genshin tidak ditemukan. Pastikan Genshin terpasang dan pernah dibuka."
                else ->
                    "Gagal: graphicsSetting.ini tidak ada. Isi folder: " +
                        lines(base).take(8).joinToString(", ")
            }
        }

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
        val output = runCommand(cmds.toString())
        if (output.contains("Permission denied"))
            return "Gagal: File ditemukan, tapi ditolak saat menulis. Pastikan izin Shizuku aktif."
        return "Berhasil: Config Genshin (${files.size} file) telah diubah!"
    }

    fun restoreGenshinConfig() {
        val backups = findGenshinFiles(".bak")
        if (backups.isEmpty()) return
        runCommand(backups.joinToString("\n") {
            "cp '$it' '${it.removeSuffix(".bak")}' && rm '$it'"
        })
    }

    fun changeGenshinFps(newFps: Int) {
        val files = findGenshinFiles("")
        if (files.isEmpty()) return
        runCommand(files.joinToString("\n") { "sed -i 's/fps=[0-9]*/fps=$newFps/g' '$it'" })
    }

    // --- Renderer / Vulkan (eksperimental) ---
    /**
     * Samakan nama GPU Adreno ke format "Adreno (TM) 610".
     * Kode revisi seperti "v2" (mis. "Adreno610v2") dibuang karena daftar GPU game tidak memakainya.
     */
    private fun normalizeGpuName(raw: String): String {
        val m = Regex("""Adreno\s*(?:\(TM\)\s*)?(\d+)""", RegexOption.IGNORE_CASE).find(raw)
        return if (m != null) "Adreno (TM) ${m.groupValues[1]}" else raw.trim()
    }

    fun getDeviceGpuName(): String {
        val qcomGpu = runCommand("cat /sys/class/kgsl/kgsl-3d0/gpu_model 2>/dev/null").trim()
        if (qcomGpu.isNotEmpty() && !qcomGpu.startsWith("Error") && !qcomGpu.contains("No such file") && !qcomGpu.contains("Permission denied")) {
            return normalizeGpuName(qcomGpu)
        }
        val sfOut = runCommand("dumpsys SurfaceFlinger | grep -i 'GLES:' | head -n 1")
        if (sfOut.isNotEmpty() && !sfOut.startsWith("Error")) {
            val parts = sfOut.split(",")
            if (parts.size >= 2) return normalizeGpuName(parts[1])
        }
        return "Unknown GPU"
    }

    /**
     * renderer = "skiavk": tambahkan GPU perangkat ke daftar GPU Vulkan milik game (file dibackup dulu).
     * Selain itu: kembalikan ke bawaan. Mengembalikan pesan hasil ("" jika tidak ada yang perlu dilaporkan).
     */
    fun applyRendererConfig(ctx: Context, renderer: String): String {
        if (renderer != "skiavk") {
            restoreRendererConfig(ctx)
            return ""
        }
        val files = lines(runCommand("find $BASE_DIR -maxdepth 4 -name 'vulkan_gpu_list_config*.txt' 2>/dev/null"))
            .filter { it.endsWith(".txt") }
        if (files.isEmpty())
            return "Vulkan: file daftar GPU (vulkan_gpu_list_config) tidak ditemukan di folder Genshin."

        val gpu = getDeviceGpuName().replace("'", "")
        val cmds = StringBuilder()
        for (f in files) {
            cmds.append("[ -f '$f.bak' ] || cp '$f' '$f.bak'\n")
            if (gpu != "Unknown GPU")
                cmds.append("grep -q '$gpu' '$f' || printf '\\n%s\\n' '$gpu' >> '$f'\n")
            cmds.append("grep -q 'Adreno (TM) 610' '$f' || printf '\\n%s\\n' 'Adreno (TM) 610' >> '$f'\n")
        }
        runCommand(cmds.toString())
        runCommand("setprop debug.hwui.renderer skiavk")
        Prefs.putString(ctx, "vk_applied", "1")
        return "Vulkan: ${files.size} file daftar GPU diperbarui (GPU: $gpu). Buka ulang game dan cek opsi Vulkan di pengaturan grafik."
    }

    /** Mengembalikan file daftar GPU dari backup dan menghapus override renderer. */
    fun restoreRendererConfig(ctx: Context) {
        if (Prefs.getString(ctx, "vk_applied") != "1") return
        val backups = lines(runCommand("find $BASE_DIR -maxdepth 4 -name 'vulkan_gpu_list_config*.txt.bak' 2>/dev/null"))
            .filter { it.endsWith(".bak") }
        if (backups.isNotEmpty()) {
            runCommand(backups.joinToString("\n") { "cp '$it' '${it.removeSuffix(".bak")}' && rm '$it'" })
        }
        runCommand("setprop debug.hwui.renderer ''")
        Prefs.putString(ctx, "vk_applied", "0")
    }
}
