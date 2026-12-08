package com.rei.genshinbooster

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import java.util.Locale

object Notif {
    private const val CH_STATUS = "booster_status"
    private const val CH_ALERT = "booster_alert"
    const val ID_WATCHDOG = 101
    const val ID_OVERLAY = 102
    const val ID_ALERT = 103
    const val ID_BOOT_RECOVERY = 104

    private fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_STATUS, "Status Booster", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Peringatan Suhu", NotificationManager.IMPORTANCE_HIGH))
    }

    fun status(ctx: Context, title: String, text: String): Notification {
        ensureChannels(ctx)
        return NotificationCompat.Builder(ctx, CH_STATUS)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle(title).setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }

    fun alert(ctx: Context, title: String, text: String) {
        ensureChannels(ctx)
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title).setContentText(text)
            .setAutoCancel(true).build()
        ctx.getSystemService(NotificationManager::class.java).notify(ID_ALERT, n)
    }

    fun update(ctx: Context, id: Int, title: String, text: String) {
        ctx.getSystemService(NotificationManager::class.java).notify(id, status(ctx, title, text))
    }

    fun bootRecovery(ctx: Context, sisaDetik: Int): Notification {
        ensureChannels(ctx)
        
        val shizukuIntent = ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        val pi = if (shizukuIntent != null) {
            PendingIntent.getActivity(ctx, 0, shizukuIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        } else null

        val menit = sisaDetik / 60
        val detik = sisaDetik % 60
        // Perbaikan: Menggunakan Locale.US agar String.format tidak error/aneh di beberapa bahasa
        val waktu = String.format(Locale.US, "%02d:%02d", menit, detik)

        val builder = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("⚠️ Sistem Belum Normal")
            .setContentText("Booster masih aktif. Ketuk di sini untuk menyalakan Shizuku. Sisa waktu: $waktu")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Booster sebelumnya masih aktif, tapi HP baru menyala. Aplikasi sedang menunggu Shizuku.\n\nLANGKAH PERBAIKAN:\n1. Ketuk notifikasi ini untuk membuka aplikasi Shizuku.\n2. Nyalakan Wireless Debugging hingga Shizuku berstatus 'Running'.\n3. Kembali ke sini, sistem akan otomatis di-reset.\n\nSisa waktu tunggu: $waktu"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            // Perbaikan: setOnlyAlertOnce(true) agar tidak berbunyi setiap 5 detik
            .setOnlyAlertOnce(true) 
            .setAutoCancel(false)
        
        if (pi != null) builder.setContentIntent(pi)

        return builder.build()
    }
}
