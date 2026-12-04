package com.rei.genshinbooster

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.ServiceCompat

class OverlayMonitor : Service() {
    private lateinit var wm: WindowManager
    private var overlayView: TextView? = null
    private val handler = Handler(Looper.getMainLooper())

    private val updateRunnable = object : Runnable {
        override fun run() {
            val temp = HardwareMonitor.getBatteryTemperature(this@OverlayMonitor)
            val ram = HardwareMonitor.getAvailableRamMB(this@OverlayMonitor)
            val cpu = HardwareMonitor.getCpuTemperature()
            val cpuTxt = if (cpu > 0f) " | CPU ${cpu.toInt()}°C" else ""
            overlayView?.text = "🌡 ${temp.toInt()}°C$cpuTxt | 🧠 ${ram}MB"
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notif.status(this, "Monitor Suhu", "Overlay monitor aktif")
        ServiceCompat.startForeground(
            this, Notif.ID_OVERLAY, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (overlayView == null) {
            showOverlay()
            handler.post(updateRunnable)
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        overlayView = TextView(this).apply {
            text = "Memuat..."
            setTextColor(Color.GREEN)
            textSize = 12f
            setBackgroundColor(Color.argb(150, 0, 0, 0))
            setPadding(16, 8, 16, 8)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20; y = 100
        }
        wm.addView(overlayView, params)
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateRunnable)
        overlayView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        overlayView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
