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
        cmds.append("setprop debug.hwui.renderer \"\"\n")
        runCommand(cmds.toString())
        
        unfreezeBloatware()
        restoreThermal()
        
        Prefs.putString(ctx, "orig_saved", "0")
    }

    fun clearAllCaches() { runCommand("pm trim-caches 999G", 90_000L) }

    fun optimizeRamForGame(ctx: Context, isStreaming: Boolean, isMusic: Boolean, gamePkg: String): Int {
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

        val runningPackages = lines(runCommand("pm list packages -3"))
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }

        val cmds = StringBuilder()
        val killedList = mutableListOf<String>()

        for (pkg in runningPackages) {
            if (pkg !in protectedApps) {
                cmds.append("am force-stop $pkg\n")
                cmds.append("cmd appops set $pkg RUN_IN_BACKGROUND ignore\n")
                cmds.append("cmd appops set $pkg RUN_ANY_IN_BACKGROUND ignore\n")
                cmds.append("am set-standby-bucket $pkg restricted\n")
                killedList.add(pkg)
            }
        }

        Prefs.putString(ctx, "last_killed_apps", killedList.joinToString(","))

        if (cmds.isNotEmpty()) runCommand(cmds.toString(), 90_000L)
        return killedList.size
    }

    fun restoreBackgroundPermissions(ctx: Context) {
        val killedStr = Prefs.getString(ctx, "last_killed_apps") ?: ""
        if (killedStr.isEmpty()) return
        
        val killedApps = killedStr.split(",")
            .map { it.trim().removePrefix("package:") }
            .filter { it.isNotEmpty() && !it.startsWith("Error") }

        val cmds = StringBuilder()
        for (pkg in killedApps) {
            cmds.append("cmd appops set $pkg RUN_IN_BACKGROUND default\n")
            cmds.append("cmd appops set $pkg RUN_ANY_IN_BACKGROUND default\n")
            cmds.append("am set-standby-bucket $pkg working_set\n")
        }
        runCommand(cmds.toString())
        Prefs.putString(ctx, "last_killed_apps", "")
    }

    private val BLOATWARE_LIST = listOf(
        "com.vivo.browser", "com.vivo.appstore", "com.vivo.smartmirror", "com.vivo.easyshare", "com.vivo.email",
        "com.miui.analytics", "com.miui.msa.global", "com.xiaomi.mipicks", "com.miui.videoplayer", "com.miui.player", "com.android.browser",
        "com.samsung.android.bixby.agent", "com.samsung.android.app.spage", "com.samsung.android.aremoji", "com.samsung.android.app.social", "com.samsung.android.mateagent",
        "com.oppo.usercenter", "com.heytap.browser", "com.oppo.quicksearchbox",
        "com.huawei.browser", "com.huawei.appmarket", "com.huawei.gameassistant"
    )

    fun freezeBloatware() {
        val installed = lines(runCommand("pm list packages"))
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:") }
            .toSet()
            
        val cmds = StringBuilder()
        for (pkg in BLOATWARE_LIST) {
            if (pkg in installed) cmds.append("pm disable-user --user 0 $pkg\n")
        }
        runCommand(cmds.toString())
    }

    fun unfreezeBloatware() {
        val cmds = StringBuilder()
        for (pkg in BLOATWARE_LIST) {
            cmds.append("pm enable $pkg\n")
        }
        runCommand(cmds.toString())
    }

    private val THERMAL_SERVICES = listOf(
        "com.vivo.thermal", "com.qualcomm.qti.thermal", "com.miui.thermal", "com.mediatek.thermalmanager"
    )

    fun applyThermalBypass() {
        val cmds = StringBuilder()
        for (pkg in THERMAL_SERVICES) {
            cmds.append("pm disable-user --user 0 $pkg\n")
        }
        cmds.append("cmd thermalservice override-status 0\n")
        runCommand(cmds.toString())
    }

    fun restoreThermal() {
        val cmds = StringBuilder()
        for (pkg in THERMAL_SERVICES) {
            cmds.append("pm enable $pkg\n")
        }
        cmds.append("cmd thermalservice reset\n")
        runCommand(cmds.toString())
    }

    fun boostGame(pkg: String) {
        runCommand("cmd game mode performance $pkg\nam set-standby-bucket $pkg active\ncmd deviceidle whitelist +$pkg")
    }

    fun revertGameBoost(pkg: String) {
        runCommand(
            "cmd game mode standard $pkg\n" +
            "cmd deviceidle whitelist -$pkg\n" +
            "am set-standby-bucket $pkg working_set"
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
        runCommand("settings put global private_dns_mode hostname\nsettings put global private_dns_specifier 1dot1dot1dot1.cloudflare-dns.com")
    }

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
        if (files.isEmpty()) return "Gagal: graphicsSetting.ini tidak ada."
        val finalFps = if (isStreaming) 45 else fps
        val finalRes = if (isStreaming) 0.6f else res
        val finalPreset = if (isStreaming) 1 else preset

        val cmds = StringBuilder()
        for (f in files) {
            cmds.append("[ -f '$f.bak' ] || cp '$f' '$f.bak'\n")
            cmds.append("sed -i 's/preset=[0-9]*/preset=$finalPreset/g; s/fps=[0-9]*/fps=$finalFps/g; s/renderResolution=[0-9.]*/renderResolution=$finalRes/g; s/motionBlur=[0-9]*/motionBlur=0/g' '$f'\n")
        }
        runCommand(cmds.toString())
        return "Berhasil: Config Genshin diubah!"
    }

    fun restoreGenshinConfig() {
        val backups = findGenshinFiles(".bak")
        if (backups.isEmpty()) return
        runCommand(backups.joinToString("\n") { "cp '$it' '${it.removeSuffix(".bak")}' && rm '$it'" })
    }

    fun changeGenshinFps(newFps: Int) {
        val files = findGenshinFiles("")
        if (files.isEmpty()) return
        runCommand(files.joinToString("\n") { "sed -i 's/fps=[0-9]*/fps=$newFps/g' '$it'" })
    }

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

    fun applyRendererConfig(ctx: Context, renderer: String): String {
        if (renderer != "skiavk") {
            restoreRendererConfig(ctx)
            return ""
        }
        val files = lines(runCommand("find $BASE_DIR -maxdepth 4 -name 'vulkan_gpu_list_config*.txt' 2>/dev/null")).filter { it.endsWith(".txt") }
        if (files.isEmpty()) return "Vulkan: file daftar GPU tidak ditemukan."

        val gpu = getDeviceGpuName().replace("'", "")
        val cmds = StringBuilder()
        for (f in files) {
            cmds.append("[ -f '$f.bak' ] || cp '$f' '$f.bak'\n")
            if (gpu != "Unknown GPU") cmds.append("grep -q '$gpu' '$f' || printf '\\n%s\\n' '$gpu' >> '$f'\n")
            cmds.append("grep -q 'Adreno (TM) 610' '$f' || printf '\\n%s\\n' 'Adreno (TM) 610' >> '$f'\n")
        }
        runCommand(cmds.toString())
        runCommand("setprop debug.hwui.renderer skiavk")
        Prefs.putString(ctx, "vk_applied", "1")
        return "Vulkan: daftar GPU diperbarui."
    }

    fun restoreRendererConfig(ctx: Context) {
        if (Prefs.getString(ctx, "vk_applied") != "1") return
        val backups = lines(runCommand("find $BASE_DIR -maxdepth 4 -name 'vulkan_gpu_list_config*.txt.bak' 2>/dev/null")).filter { it.endsWith(".bak") }
        if (backups.isNotEmpty()) {
            runCommand(backups.joinToString("\n") { "cp '$it' '${it.removeSuffix(".bak")}' && rm '$it'" })
        }
        runCommand("setprop debug.hwui.renderer \"\"")
        Prefs.putString(ctx, "vk_applied", "0")
    }
}