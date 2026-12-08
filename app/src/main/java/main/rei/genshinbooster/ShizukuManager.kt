package com.rei.genshinbooster

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {
    private val SETTINGS = listOf(
        "system" to "peak_refresh_rate", "system" to "min_refresh_rate",
        "global" to "window_animation_scale", "global" to "transition_animation_scale",
        "global" to "animator_duration_scale", "global" to "private_dns_mode",
        "global" to "private_dns_specifier"
    )

    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
    }

    fun isRunning(): Boolean = try { Shizuku.pingBinder() } catch (e: Throwable) { false }
    fun checkPermission(): Boolean = try { isRunning() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (e: Throwable) { false }
    fun requestPermission(requestCode: Int) { Shizuku.requestPermission(requestCode) }

    fun runCommand(command: String, timeoutMs: Long = 180_000L): String {
        if (!checkPermission()) return "Error: izin Shizuku belum diberikan."
        return try {
            val p = newProcessMethod.invoke(null, arrayOf("sh", "-c", "{ $command\n} 2>&1"), null, null) as Process
            val sb = StringBuffer()
            val reader = Thread { try { p.inputStream.bufferedReader().use { sb.append(it.readText()) } } catch (e: Exception) { } }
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

    // Gagal di level Shizuku (izin/binder hilang atau waktu habis)
    private fun transportFailed(out: String) = !checkPermission() || out.contains("Error: perintah melewati batas waktu")

    fun restoreOriginals(ctx: Context): Boolean {
        if (Prefs.getString(ctx, "orig_saved") != "1") return true
        val cmds = StringBuilder()
        for ((ns, key) in SETTINGS) {
            val v = Prefs.getString(ctx, "orig_${ns}_$key") ?: ""
            if (v.isEmpty()) continue
            if (v == "null") cmds.append("settings delete $ns $key\n") else cmds.append("settings put $ns $key '$v'\n")
        }
        cmds.append("setprop debug.hwui.renderer \"\"\n")
        val out = runCommand(cmds.toString())
        val settingsOk = !transportFailed(out) && !out.contains("Error") && !out.contains("Exception") && !out.contains("Permission denied")

        // WhatsApp hanya dipulihkan jika pernah diubah lewat tombol overlay
        if (Prefs.getString(ctx, "wa_touched") == "1") {
            val waOut = runCommand("cmd appops set com.whatsapp RUN_IN_BACKGROUND default\ncmd appops set com.whatsapp RUN_ANY_IN_BACKGROUND default\nam set-standby-bucket com.whatsapp working_set\ncmd deviceidle whitelist -com.whatsapp")
            if (!transportFailed(waOut)) Prefs.putString(ctx, "wa_touched", "0")
        }

        // Selalu dijalankan, tidak bergantung pada hasil perintah di atas
        val bloatOk = unfreezeBloatware(ctx)
        restoreThermal()

        val ok = settingsOk && bloatOk
        if (ok) {
            Prefs.putString(ctx, "orig_saved", "0")
            Prefs.putString(ctx, "wa_state", "")
        }
        return ok
    }

    fun optimizeSelf(ctx: Context) {
        val pkg = ctx.packageName
        runCommand("cmd deviceidle whitelist +$pkg\ncmd appops set $pkg RUN_IN_BACKGROUND allow\ncmd appops set $pkg RUN_ANY_IN_BACKGROUND allow\nam set-standby-bucket $pkg active")
    }

    fun clearAllCaches() { runCommand("pm trim-caches 999G", 90_000L) }

    fun optimizeRamForGame(ctx: Context, isStreaming: Boolean, isMusic: Boolean, gamePkg: String): Int {
        val protectedApps = mutableSetOf(ctx.packageName, "moe.shizuku.privileged.api", gamePkg, "com.google.android.gms", "com.android.systemui", "com.android.settings", "com.android.phone", "com.android.bluetooth")
        if (isStreaming) protectedApps.addAll(listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.google.android.youtube", "com.facebook.katana", "tv.twitch.android.app"))
        if (isMusic) protectedApps.addAll(listOf("com.spotify.music", "com.google.android.apps.youtube.music", "com.joox", "com.apple.android.music", "com.amazon.mp3"))
        protectedApps.addAll(Prefs.getWhitelist(ctx))

        val ime = runCommand("settings get secure default_input_method").substringBefore('/').trim()
        if (ime.contains('.')) protectedApps.add(ime)
        val home = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        if (home != null) protectedApps.add(home)

        val runningPackages = lines(runCommand("pm list packages -3")).filter { it.startsWith("package:") }.map { it.removePrefix("package:") }
        val cmds = StringBuilder()
        val killedList = mutableListOf<String>()

        for (pkg in runningPackages) {
            if (pkg !in protectedApps) {
                cmds.append("am force-stop $pkg\ncmd appops set $pkg RUN_IN_BACKGROUND ignore\ncmd appops set $pkg RUN_ANY_IN_BACKGROUND ignore\nam set-standby-bucket $pkg restricted\n")
                killedList.add(pkg)
            }
        }
        val oldKilled = (Prefs.getString(ctx, "last_killed_apps") ?: "").split(",").filter { it.isNotEmpty() }
        Prefs.putString(ctx, "last_killed_apps", (oldKilled + killedList).distinct().joinToString(","))
        if ("com.whatsapp" in killedList) Prefs.putString(ctx, "wa_state", "frozen")
        if (cmds.isNotEmpty()) runCommand(cmds.toString(), 90_000L)
        return killedList.size
    }

    fun restoreBackgroundPermissions(ctx: Context): Boolean {
        val killedStr = Prefs.getString(ctx, "last_killed_apps") ?: ""
        if (killedStr.isEmpty()) return true
        val killedApps = killedStr.split(",").map { it.trim().removePrefix("package:") }.filter { it.isNotEmpty() && !it.startsWith("Error") }
        val cmds = StringBuilder()
        for (pkg in killedApps) { 
            cmds.append("cmd appops set $pkg RUN_IN_BACKGROUND default\ncmd appops set $pkg RUN_ANY_IN_BACKGROUND default\nam set-standby-bucket $pkg working_set\n") 
        }
        val out = runCommand(cmds.toString(), 180_000L)
        if (transportFailed(out)) return false
        Prefs.putString(ctx, "last_killed_apps", "")
        return true
    }

    fun setWhatsAppState(ctx: Context, active: Boolean) {
        Prefs.putString(ctx, "wa_touched", "1")
        Prefs.putString(ctx, "wa_state", if (active) "active" else "frozen")
        if (active) {
            runCommand(
                "cmd appops set com.whatsapp RUN_IN_BACKGROUND allow\n" +
                "cmd appops set com.whatsapp RUN_ANY_IN_BACKGROUND allow\n" +
                "am set-standby-bucket com.whatsapp active\n" +
                "cmd deviceidle whitelist +com.whatsapp"
            )
        } else {
            runCommand(
                "am force-stop com.whatsapp\n" +
                "cmd appops set com.whatsapp RUN_IN_BACKGROUND ignore\n" +
                "cmd appops set com.whatsapp RUN_ANY_IN_BACKGROUND ignore\n" +
                "am set-standby-bucket com.whatsapp restricted\n" +
                "cmd deviceidle whitelist -com.whatsapp"
            )
        }
    }

    private val BLOATWARE_LIST = listOf("com.vivo.browser", "com.vivo.appstore", "com.vivo.smartmirror", "com.vivo.easyshare", "com.vivo.email", "com.miui.analytics", "com.miui.msa.global", "com.xiaomi.mipicks", "com.miui.videoplayer", "com.miui.player", "com.android.browser", "com.samsung.android.bixby.agent", "com.samsung.android.app.spage", "com.samsung.android.aremoji", "com.samsung.android.app.social", "com.samsung.android.mateagent", "com.oppo.usercenter", "com.heytap.browser", "com.oppo.quicksearchbox", "com.huawei.browser", "com.huawei.appmarket", "com.huawei.gameassistant")

    fun freezeBloatware(ctx: Context) {
        val enabled = lines(runCommand("pm list packages -e")).filter { it.startsWith("package:") }.map { it.removePrefix("package:") }.toSet()
        val cmds = StringBuilder()
        
        val oldStr = Prefs.getString(ctx, "last_disabled_bloatware") ?: ""
        val disabledList = oldStr.split(",").filter { it.isNotEmpty() }.toMutableSet()

        for (pkg in BLOATWARE_LIST) { 
            if (pkg in enabled) {
                cmds.append("pm disable-user --user 0 $pkg\n")
                disabledList.add(pkg)
            }
        }
        Prefs.putString(ctx, "last_disabled_bloatware", disabledList.joinToString(","))
        if (cmds.isNotEmpty()) runCommand(cmds.toString())
    }

    fun unfreezeBloatware(ctx: Context): Boolean {
        val disabledStr = Prefs.getString(ctx, "last_disabled_bloatware") ?: ""
        val disabledApps = disabledStr.split(",").filter { it.isNotEmpty() }
        val cmds = StringBuilder()
        for (pkg in disabledApps) { cmds.append("pm enable $pkg\n") }
        if (cmds.isNotEmpty() && transportFailed(runCommand(cmds.toString()))) return false
        Prefs.putString(ctx, "last_disabled_bloatware", "")
        return true
    }

    private val THERMAL_SERVICES = listOf("com.vivo.thermal", "com.qualcomm.qti.thermal", "com.miui.thermal", "com.mediatek.thermalmanager")

    fun applyThermalBypass() {
        val cmds = StringBuilder()
        for (pkg in THERMAL_SERVICES) { cmds.append("pm disable-user --user 0 $pkg\n") }
        cmds.append("cmd thermalservice override-status 0\n")
        runCommand(cmds.toString())
    }

    fun restoreThermal() {
        val cmds = StringBuilder()
        for (pkg in THERMAL_SERVICES) { cmds.append("pm enable $pkg\n") }
        cmds.append("cmd thermalservice reset\n")
        runCommand(cmds.toString())
    }

    fun boostGame(pkg: String) { runCommand("cmd game mode performance $pkg\nam set-standby-bucket $pkg active\ncmd deviceidle whitelist +$pkg") }
    fun revertGameBoost(pkg: String) { runCommand("cmd game mode standard $pkg\ncmd deviceidle whitelist -$pkg\nam set-standby-bucket $pkg working_set") }

    fun applySystemTweaks(hz: Float) {
        runCommand("settings put global window_animation_scale 0.0\nsettings put global transition_animation_scale 0.0\nsettings put global animator_duration_scale 0.0\nsettings put system peak_refresh_rate $hz\nsettings put system min_refresh_rate $hz")
    }

    fun enableCloudflareDns() { runCommand("settings put global private_dns_mode hostname\nsettings put global private_dns_specifier 1dot1dot1dot1.cloudflare-dns.com") }

    private fun normalizeGpuName(raw: String): String {
        val m = Regex("""Adreno\s*(?:\(TM\)\s*)?(\d+)""", RegexOption.IGNORE_CASE).find(raw)
        return if (m != null) "Adreno (TM) ${m.groupValues[1]}" else raw.trim()
    }

    fun getDeviceGpuName(): String {
        val qcomGpu = runCommand("cat /sys/class/kgsl/kgsl-3d0/gpu_model 2>/dev/null").trim()
        if (qcomGpu.isNotEmpty() && !qcomGpu.startsWith("Error") && !qcomGpu.contains("No such file") && !qcomGpu.contains("Permission denied")) return normalizeGpuName(qcomGpu)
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
        runCommand("setprop debug.hwui.renderer skiavk")
        Prefs.putString(ctx, "vk_applied", "1")
        return "Vulkan: OS renderer diubah."
    }

    fun restoreRendererConfig(ctx: Context) {
        if (Prefs.getString(ctx, "vk_applied") != "1") return
        runCommand("setprop debug.hwui.renderer \"\"")
        Prefs.putString(ctx, "vk_applied", "0")
    }
}
