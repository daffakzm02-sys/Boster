package com.rei.genshinbooster

import android.app.Application
import android.content.Intent
import android.os.Build
import android.util.Log

/** Jika aplikasi crash, tampilkan teks errornya di layar agar bisa disalin dan dikirim. */
class BoosterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 28 && getProcessName().endsWith(":crash")) return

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
            } catch (_: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }
}
