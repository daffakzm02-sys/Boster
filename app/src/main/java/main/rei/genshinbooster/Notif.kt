package com.rei.genshinbooster

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat

object Notif {
    private const val CH_STATUS = "booster_status"
    private const val CH_ALERT = "booster_alert"
    const val ID_WATCHDOG = 101
    const val ID_OVERLAY = 102
    const val ID_ALERT = 103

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
}
