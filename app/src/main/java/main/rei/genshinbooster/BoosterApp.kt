package com.rei.genshinbooster

import android.app.Application
import android.content.Intent
import android.util.Log
import java.io.File

/** Jika aplikasi crash, tampilkan teks errornya di layar agar bisa disalin dan dikirim. */
class BoosterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Proses :crash tidak boleh memasang handler (mencegah loop jika CrashActivity ikut crash)
        if (isCrashProcess()) return

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val trace = Log.getStackTraceString(error).take(8000)
                startActivity(
                    Intent(this, CrashActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra("trace", trace)
                )
                Thread.sleep(500)
            } catch (e: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun isCrashProcess(): Boolean = try {
        File("/proc/self/cmdline").readText().trim('\u0000', ' ').endsWith(":crash")
    } catch (e: Exception) { false }
}
