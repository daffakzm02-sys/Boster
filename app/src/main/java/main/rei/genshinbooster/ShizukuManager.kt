package com.rei.genshinbooster

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuManager {
    // Gunakan path absolute, jangan /sdcard/ untuk menghindari blokir Vivo
    private const val GENSHIN_DIR = "/storage/emulated/0/Android/data/com.miHoYo.GenshinImpact/files"

    private val SETTINGS = listOf(
        "system" to "peak_refresh_rate",
        "system" to "min_refresh_rate",
        "global" to "window_animation_scale",
        "global" to "transition_animation_scale",
        "global" to "animator_duration_scale",
        "global" to "private_dns_mode",
        "global" to "private_dns_specifier"
    )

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

    // --- METODE BARU: Baca Folder via LS ---
    private fun findGenshinFiles(suffix: String): List<String> {
        // 1. Minta daftar folder UID di dalam folder files
        val cmdLs = "ls -1 $GENSHIN_DIR 2>/dev/null"
        val folders = lines(runCommand(cmdLs))
        
        val files = mutableListOf<String>()
        
        // 2. Cek satu per satu folder UID tersebut
        for (folder in folders) {
            if (folder.isEmpty()) continue
            val filePath = "$GENSHIN_DIR/$folder/graphicsSetting.ini$suffix"
            
            // Cek apakah file benar-benar ada di folder itu
            val checkFile = runCommand("[ -f '$filePath' ] && echo 'ADA'")
            if (checkFile.contains("ADA")) {
                files.add(filePath)
            }
        }
        return files
    }

    fun applyGenshinConfig(fps: Int, preset: Int, res: Float, isStreaming: Boolean): String {
        val files = findGenshinFiles("")
        
        // JIKA FILE TIDAK DITEMUKAN
        if (files.isEmpty()) {
            // Cek apakah folder dasarnya ada
            val checkBase = runCommand("ls $GENSHIN_DIR")
            if (checkBase.contains("Permission denied") || checkBase.isEmpty()) {
                return "Gagal: Sistem memblokir akses folder. Gunakan ZArchiver untuk memindahkan folder files ke /sdcard/GenshinBackup/."
            } else {
                return "Gagal: Genshin belum membuat file config. Buka Genshin, ubah pengaturan grafik, lalu simpan."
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
        
        // Jika output mengandung 'Permission denied' padahal file ketemu
        if (output.contains("Permission denied")) {
            return "Gagal: File ditemukan, tapi Shizuku ditolak saat menulis. Buka ZArchiver, pastikan izin Shizuku aktif."
        }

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
        val cmds = StringBuilder()
        for (f in files) {
            cmds.append("sed -i 's/fps=[0-9]*/fps=$newFps/g' '$f'\n")
        }
        runCommand(cmds.toString())
    }

    // ... (Sisa fungsi saveOriginals, clearAllCaches, killAllApps, dll biarkan sama)
}