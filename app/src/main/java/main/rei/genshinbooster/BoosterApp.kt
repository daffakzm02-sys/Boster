package com.rei.genshinbooster

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import kotlin.system.exitProcess

class BoosterApp : Application() {

    private fun isCrashProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            val pid = Process.myPid()
            val am = getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            am.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
        return processName != null && processName.endsWith(":crash")
    }

    override fun onCreate() {
        super.onCreate()

        // Jangan jalankan apa-apa jika ini adalah proses :crash
        if (isCrashProcess()) return

        // HAPUS blok Recovery otomatis di sini. 
        // Biarkan BootResetService yang menangani recovery saat HP menyala.

        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            val intent = Intent(this, CrashActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra("trace", throwable.stackTraceToString().take(8000))
            }
            startActivity(intent)
            try { Thread.sleep(500) } catch (e: InterruptedException) {}
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }
}
