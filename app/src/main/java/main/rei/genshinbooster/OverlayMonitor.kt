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
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

class OverlayMonitor : Service() {
    private lateinit var wm: WindowManager
    private var bubbleView: View? = null
    private var settingsView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    
    private lateinit var layoutContent: View
    private lateinit var tvTemp: TextView
    private lateinit var tvRam: TextView
    private lateinit var tvPing: TextView
    private lateinit var btnWhatsapp: Button
    
    private var isExpanded = false
    private var isWaActive = false
    private var activeGamePkg: String? = null

    private val updateRunnable = object : Runnable {
        override fun run() {
            val cpuTemp = HardwareMonitor.getCpuTemperature()
            val batTemp = HardwareMonitor.getBatteryTemperature(this@OverlayMonitor)
            val ram = HardwareMonitor.getAvailableRamMB(this@OverlayMonitor)
            
            tvTemp.text = "🌡 ${cpuTemp.toInt()}°C | 🔋 ${batTemp.toInt()}°C"
            tvRam.text = "🧠 ${ram} MB"
            
            CoroutineScope(Dispatchers.IO).launch {
                val ping = getPing()
                withContext(Dispatchers.Main) { tvPing.text = "📶 $ping" }
            }
            
            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        activeGamePkg = intent?.getStringExtra("GAME_PKG")
        
        val n = Notif.status(this, "Monitor Aktif", "Gelembung monitor berjalan")
        ServiceCompat.startForeground(this, Notif.ID_OVERLAY, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) showOverlay()
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        val view = LayoutInflater.from(this).inflate(R.layout.bubble_monitor, null)
        bubbleView = view
        
        layoutContent = view.findViewById(R.id.layoutContent)
        tvTemp = view.findViewById(R.id.tvTemp)
        tvRam = view.findViewById(R.id.tvRam)
        tvPing = view.findViewById(R.id.tvPing)
        
        val ivSettings = view.findViewById<ImageView>(R.id.ivSettings)
        val ivClose = view.findViewById<ImageView>(R.id.ivClose)
        val btnReboost = view.findViewById<Button>(R.id.btnReboost)
        btnWhatsapp = view.findViewById(R.id.btnWhatsapp)

        view.alpha = Prefs.getBubbleOpacity(this)

        // PERBAIKAN 5: FLAG_SECURE dihapus agar tidak merusak screenshot/live streaming
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or 
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 200
        }

        wm.addView(view, params)

        setupSwipe(view)

        ivClose.setOnClickListener { stopSelf() }
        ivSettings.setOnClickListener { showSettingsOverlay() }

        btnReboost.setOnClickListener {
            Toast.makeText(this, "Melakukan Boost Ulang...", Toast.LENGTH_SHORT).show()
            CoroutineScope(Dispatchers.IO).launch {
                val pkg = activeGamePkg ?: Prefs.selectedGame(this@OverlayMonitor)
                if (pkg.isNotEmpty()) BoostEngine.boost(this@OverlayMonitor, pkg)
                withContext(Dispatchers.Main) {
                    isWaActive = Prefs.getString(this@OverlayMonitor, "wa_state") == "active"
                    updateWaButtonUI()
                }
            }
        }

        isWaActive = Prefs.getString(this, "wa_state") == "active"
        updateWaButtonUI()
        btnWhatsapp.setOnClickListener {
            isWaActive = !isWaActive
            Prefs.putString(this, "wa_state", if (isWaActive) "active" else "frozen")
            updateWaButtonUI()
            Toast.makeText(this, if (isWaActive) "Menghidupkan WhatsApp..." else "Membekukan WhatsApp...", Toast.LENGTH_SHORT).show()
            CoroutineScope(Dispatchers.IO).launch { ShizukuManager.setWhatsAppState(this@OverlayMonitor, isWaActive) }
        }

        handler.post(updateRunnable)
    }

    private fun updateWaButtonUI() {
        if (isWaActive) {
            btnWhatsapp.text = "WA: Aktif"
            btnWhatsapp.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#25D366"))
        } else if (Prefs.getString(this, "wa_state") != "frozen") {
            btnWhatsapp.text = "WA: Normal"
            btnWhatsapp.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#757575"))
        } else {
            btnWhatsapp.text = "WA: Beku"
            btnWhatsapp.backgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF5252"))
        }
    }

    private fun setupSwipe(view: View) {
        val swipeDir = Prefs.getSwipeDirection(this)
        var startX = 0f
        var startY = 0f
        var initialX = 0f
        var initialY = 0f
        var isDragging = false

        view.findViewById<View>(R.id.bubbleContainer).setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    initialX = event.rawX
                    initialY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - initialX
                    val dy = event.rawY - initialY
                    
                    if (!isDragging && (Math.abs(dx) > 15 || Math.abs(dy) > 15)) {
                        if (Math.abs(dy) >= Math.abs(dx)) {
                            isDragging = true 
                        }
                    }
                    
                    if (isDragging) {
                        params?.let { p ->
                            p.x += dx.toInt()
                            p.y += dy.toInt()
                            wm.updateViewLayout(view, p)
                        }
                        initialX = event.rawX
                        initialY = event.rawY
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val totalDx = event.rawX - startX
                    val totalDy = event.rawY - startY
                    
                    if (!isDragging && Math.abs(totalDx) > 70 && Math.abs(totalDy) < 70) {
                        if ((swipeDir == "right" && totalDx > 0) || (swipeDir == "left" && totalDx < 0)) {
                            toggleExpand()
                        }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleExpand() {
        isExpanded = !isExpanded
        layoutContent.visibility = if (isExpanded) View.VISIBLE else View.GONE
    }

    private fun showSettingsOverlay() {
        if (settingsView != null) return
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_settings, null)
        settingsView = view
        
        val etOpacity = view.findViewById<EditText>(R.id.etOpacity)
        val spinnerDir = view.findViewById<Spinner>(R.id.spinnerDir)
        
        etOpacity.setText(Prefs.getBubbleOpacity(this).toString())
        spinnerDir.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, arrayOf("Geser Kanan", "Geser Kiri"))
        spinnerDir.setSelection(if (Prefs.getSwipeDirection(this) == "left") 1 else 0)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        view.findViewById<Button>(R.id.btnCancel).setOnClickListener {
            wm.removeView(settingsView)
            settingsView = null
        }

        view.findViewById<Button>(R.id.btnSave).setOnClickListener {
            val opacity = etOpacity.text.toString().toFloatOrNull()?.coerceIn(0.2f, 1.0f) ?: 0.8f
            Prefs.setBubbleOpacity(this, opacity)
            bubbleView?.alpha = opacity
            
            val dir = if (spinnerDir.selectedItemPosition == 1) "left" else "right"
            Prefs.setSwipeDirection(this, dir)
            
            wm.removeView(settingsView)
            settingsView = null
        }

        wm.addView(settingsView, params)
    }

    private fun getPing(): String {
        return try {
            val process = Runtime.getRuntime().exec("ping -c 1 -W 1 8.8.8.8")
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            var line: String?
            var pingTime = "--"
            while (reader.readLine().also { line = it } != null) {
                if (line!!.contains("time=")) {
                    pingTime = line!!.substringAfter("time=").substringBefore(" ms") + " ms"
                    break
                }
            }
            pingTime
        } catch (e: Exception) { "--" }
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateRunnable)
        bubbleView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        settingsView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        bubbleView = null
        settingsView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}