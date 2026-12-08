package com.rei.genshinbooster

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            if (Prefs.isBoosted(context)) {
                val serviceIntent = Intent(context, BootResetService::class.java)
                ContextCompat.startForegroundService(context, serviceIntent)
            }
        }
    }
}
