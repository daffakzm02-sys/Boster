package com.rei.genshinbooster

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Locale
import java.util.concurrent.TimeUnit

class OverlayMonitor : Service() {
    private lateinit var wm: WindowManager
    private var bubbleView: View? = null
    private var settingsView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var panel: LinearLayout
    private lateinit var handle: LinearLayout
    private lateinit var tvFpsMini: TextView
    private lateinit var ringCpu: RingView
    private lateinit var ringGpu: RingView
    private lateinit var tvFps: TextView
    private lateinit var tvFpsHint: TextView
    private lateinit var tvBattery: TextView
    private lateinit var tvInfo: TextView
    private lateinit var tileWa: Tile
    private lateinit var tileBoost: Tile

    @Volatile private var activeGamePkg: String? = null
    @Volatile private var lastActiveGamePkg: String? = null

    private val sessionStart = SystemClock.elapsedRealtime()
    private var boostBusy = false
    @Volatile private var usageBusy = false
    @Volatile private var hwBusy = false
    private var pingBusy = false
    @Volatile private var lastPing = "--"

    @Volatile private var prevCpuTotal = -1L
    @Volatile private var prevCpuIdle = 0L

    @Volatile private var fpsLayer: String? = null
    @Volatile private var fpsMode = 0 // 0 = SurfaceFlinger, 1 = TimeStats
    @Volatile private var rediscovered = false
    @Volatile private var discoverFailCount = 0
    @Volatile private var rediscoverFailCount = 0

    @Volatile private var prevLastTs = 0L
    @Volatile private var fpsNextDiscovery = 0L
    @Volatile private var lastFpsHint = ""

    @Volatile private var prevTsFrames = HashMap<String, Long>()
    @Volatile private var prevTsTime = 0L
    @Volatile private var tsFailCount = 0

    @Volatile private var lastGoodFps = -1
    @Volatile private var lastGoodTime = 0L
    @Volatile private var fpsHeld = false
    private var pingTick = 0
    @Volatile private var zeroFpsCount = 0

    private val updateRunnable = object : Runnable {
        override fun run() {
            if (!hwBusy) {
                hwBusy = true
                scope.launch {
                    try {
                        val cpuTemp = HardwareMonitor.getCpuTemperature()
                        val batTemp = HardwareMonitor.getBatteryTemperature(this@OverlayMonitor)
                        val ram = HardwareMonitor.getAvailableRamMB(this@OverlayMonitor)
                        val battery = (getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

                        withContext(Dispatchers.Main) {
                            tvBattery.text = "$battery%"
                            val cpuTxt = if (cpuTemp > 0f) "CPU ${cpuTemp.toInt()}°C · " else ""
                            tvInfo.text = "⏱ ${formatDuration(SystemClock.elapsedRealtime() - sessionStart)} · $cpuTxt🔋 ${batTemp.toInt()}°C · 🧠 ${ram} MB · 📶 $lastPing"
                        }
                    } catch (e: Throwable) {
                    } finally {
                        hwBusy = false
                    }
                }
            }

            refreshUsage()
            refreshPing()

            handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val pkgIntent = intent?.getStringExtra("GAME_PKG")
        if (pkgIntent != null) {
            activeGamePkg = pkgIntent
        }

        val n = Notif.status(this, "Monitor Aktif", "Panel monitor berjalan")
        ServiceCompat.startForeground(this, Notif.ID_OVERLAY, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (bubbleView == null) {
            if (pkgIntent == null) {
                activeGamePkg = null
            }

            showOverlay()

            if (pkgIntent == null && !Prefs.isBoosted(this)) {
                recoverLeftovers()
            }
        }
        return START_NOT_STICKY
    }

    private fun dp(v: Int) = UiKit.dp(this, v)
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun box(color: String, radius: Int) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(radius).toFloat()
    }

    private fun label(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.WHITE)
    }

    private fun small(value: String) = label(value, 10f).apply {
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor("#9F8FBF"))
    }

    private fun panelWidth(): Int =
        Math.min(dp(340), (resources.displayMetrics.widthPixels * 0.92f).toInt())

    private class Tile(val root: LinearLayout, val icon: TextView, val label: TextView)

    private fun makeTile(iconText: String, labelText: String, onClick: () -> Unit): Tile {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(2), dp(6), dp(2), dp(2))
        }
        val icon = TextView(this).apply {
            text = iconText
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = box("#33FFFFFF", 14)
        }
        root.addView(icon, LinearLayout.LayoutParams(dp(52), dp(52)))
        val lbl = TextView(this).apply {
            text = labelText
            textSize = 10f
            gravity = Gravity.CENTER
            maxLines = 2
            setTextColor(Color.parseColor("#C9BFE0"))
            setPadding(0, dp(4), 0, 0)
        }
        root.addView(lbl, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.setOnClickListener { onClick() }
        return Tile(root, icon, lbl)
    }

    private fun setTileActive(t: Tile, active: Boolean, color: String = "#C77DFF") {
        t.icon.background = box(if (active) color else "#33FFFFFF", 14)
        t.label.setTextColor(if (active) Color.WHITE else Color.parseColor("#C9BFE0"))
    }

    private fun showOverlay() {
        val root = LinearLayout(this)
        bubbleView = root

        handle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        tvFpsMini = TextView(this).apply {
            text = "--"
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = box("#CC140A24", 8)
            setPadding(dp(5), dp(2), dp(5), dp(2))
        }
        val bar = View(this).apply { background = box("#CCC77DFF", 4) }
        handle.addView(tvFpsMini, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        handle.addView(bar, LinearLayout.LayoutParams(dp(14), dp(70)).apply { topMargin = dp(4) })
        handle.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (Build.VERSION.SDK_INT >= 29) v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
        }

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = box("#F2140A24", 22)
            setPadding(dp(14), dp(8), dp(14), dp(14))
            visibility = View.GONE
        }

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val btnSettings = label("⚙", 20f).apply { setPadding(dp(6), 0, dp(6), 0) }
        val title = label("MONITOR", 12f).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        header.addView(View(this), LinearLayout.LayoutParams(dp(32), 1))
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(btnSettings)
        panel.addView(header)

        ringCpu = RingView(this, "CPU", "#4DE8C2")
        ringGpu = RingView(this, "GPU", "#C77DFF")
        tvFps = label("--", 28f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER }
        tvBattery = label("--%", 20f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER }

        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        left.addView(tvFps)
        tvFpsHint = small("FPS")
        left.addView(tvFpsHint)
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        right.addView(tvBattery)
        right.addView(small("Baterai"))

        val topRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        topRow.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        for (ring in listOf(ringCpu, ringGpu)) {
            topRow.addView(ring, LinearLayout.LayoutParams(dp(92), dp(92)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
        }
        topRow.addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(topRow)

        tileWa = makeTile("💬", "WA") { toggleWa() }
        tileBoost = makeTile("⚡", "Boost ulang") { reBoost() }

        val tilesRow = LinearLayout(this)
        for (t in listOf(tileWa, tileBoost)) {
            tilesRow.addView(t.root, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        panel.addView(tilesRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        tvInfo = label("--", 11f).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#B8AED0"))
        }
        panel.addView(tvInfo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply { y = dp(8) }

        root.alpha = Prefs.getBubbleOpacity(this)
        root.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE && panel.visibility == View.VISIBLE && settingsView == null) {
                setExpanded(false)
            }
            false
        }
        arrangeSide(root)
        wm.addView(root, params)

        setupSwipe(handle, opening = true)
        setupSwipe(panel, opening = false)

        btnSettings.setOnClickListener { showSettingsOverlay() }

        updateWaButtonUI()
        handler.post(updateRunnable)
    }

    private fun arrangeSide(root: LinearLayout) {
        val onLeft = Prefs.getSwipeDirection(this) == "right"
        root.removeAllViews()
        val handleParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        val panelParams = LinearLayout.LayoutParams(panelWidth(), LinearLayout.LayoutParams.WRAP_CONTENT)
        if (onLeft) {
            root.addView(panel, panelParams)
            root.addView(handle, handleParams)
        } else {
            root.addView(handle, handleParams)
            root.addView(panel, panelParams)
        }
        params?.gravity = Gravity.TOP or (if (onLeft) Gravity.START else Gravity.END)
    }

    private fun toggleWa() {
        val nowActive = Prefs.getString(this, "wa_state") != "active"
        toast(if (nowActive) "Menghidupkan WhatsApp..." else "Membekukan WhatsApp...")
        scope.launch {
            try {
                ShizukuManager.setWhatsAppState(this@OverlayMonitor, nowActive)
                withContext(Dispatchers.Main) { updateWaButtonUI() }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) {
                    try {
                        updateWaButtonUI()
                        toast("Gagal: ${e.message ?: "error"}")
                    } catch (_: Throwable) {}
                }
            }
        }
    }

    private fun updateWaButtonUI() {
        when (Prefs.getString(this, "wa_state")) {
            "active" -> { tileWa.label.text = "WA aktif"; setTileActive(tileWa, true, "#25D366") }
            "frozen" -> { tileWa.label.text = "WA beku"; setTileActive(tileWa, false) }
            else -> { tileWa.label.text = "WA normal"; setTileActive(tileWa, false) }
        }
    }

    private fun reBoost() {
        val pkg = activeGamePkg ?: Prefs.selectedGame(this)
        if (pkg.isEmpty()) { toast("Pilih game dulu di aplikasi."); return }
        if (boostBusy) { toast("Masih memproses..."); return }
        boostBusy = true
        toast("Menjalankan boost...")
        scope.launch {
            val msg = try {
                BoostEngine.boost(this@OverlayMonitor, pkg)
            } catch (e: Throwable) { "Gagal: ${e.message}" }
            withContext(Dispatchers.Main) {
                boostBusy = false
                try {
                    updateWaButtonUI()
                    toast(msg)
                } catch (_: Throwable) {}
            }
        }
    }

    private fun recoverLeftovers() {
        scope.launch {
            try {
                val dnd = Prefs.getString(this@OverlayMonitor, "ov_dnd_orig")
                if (!dnd.isNullOrEmpty()) {
                    val mode = when (dnd) { "1" -> "priority"; "2" -> "none"; "3" -> "alarms"; else -> "off" }
                    ShizukuManager.runCommand("cmd notification set_dnd $mode", 8_000L)
                    Prefs.putString(this@OverlayMonitor, "ov_dnd_orig", "")
                }
                val bri = Prefs.getString(this@OverlayMonitor, "ov_bri_orig")
                if (bri == "0" || bri == "1") {
                    ShizukuManager.runCommand("settings put system screen_brightness_mode $bri", 8_000L)
                }
                if (!bri.isNullOrEmpty()) Prefs.putString(this@OverlayMonitor, "ov_bri_orig", "")
            } catch (e: Throwable) {
            }
        }
    }

    private fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"
    private data class Sample(val cpu: Int, val gpu: Int, val fps: Int, val hint: String)

    private fun usageCommand(fallbackPkg: String?, mode: Int, discover: Boolean): String {
        val base = "echo CPU; head -n 1 /proc/stat; " +
            "echo GPUP; cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage 2>/dev/null; " +
            "echo GPUB; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; " +
            "echo GPUM; cat /sys/class/misc/mali0/device/utilisation 2>/dev/null; " +
            "echo GPUM2; cat /sys/kernel/debug/mali0/gpu_utilization 2>/dev/null; "

        val fb = (fallbackPkg ?: "").replace("'", "")

        if (mode == 1) {
            return base + "dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1; " +
                "echo TS; dumpsys SurfaceFlinger --timestats -dump -maxlayers 50; echo END"
        }

        val cached = fpsLayer
        if (!discover) {
            return if (cached != null) {
                base + "echo LAYER; echo CACHED; echo LAT; dumpsys SurfaceFlinger --latency ${shQuote(cached)}; echo END"
            } else base + "echo END"
        }

        val find =
            "P='$fb'; " +
            "if [ -z \"\$P\" ]; then " +
                "F=\$(dumpsys window 2>/dev/null | grep -m1 mCurrentFocus); " +
                "P=\$(echo \"\$F\" | sed -n 's/.* \\([A-Za-z0-9_.]*\\)\\/.*/\\1/p'); " +
            "fi; " +
            "if [ -n \"\$P\" ]; then " +
                "L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -i surfaceview | grep -i blast | head -n 1); " +
                "[ -z \"\$L\" ] && L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -i blast | head -n 1); " +
                "[ -z \"\$L\" ] && L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -vi background | grep -i surfaceview | head -n 1); " +
                "[ -z \"\$L\" ] && L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -vi background | head -n 1); " +
            "fi; " +
            "echo PKG; echo \"\$P\"; echo LAYER; echo \"\$L\"; echo LAT; [ -n \"\$L\" ] && dumpsys SurfaceFlinger --latency \"\$L\"; "
        return base + find + "echo END"
    }

    private fun refreshUsage() {
        if (usageBusy) return
        usageBusy = true

        val fallback = activeGamePkg ?: Prefs.selectedGame(this)

        if (fallback != lastActiveGamePkg) {
            fpsLayer = null
            fpsMode = 0
            tsFailCount = 0
            lastActiveGamePkg = fallback

            lastGoodFps = -1
            lastGoodTime = 0L
            fpsHeld = false
            fpsNextDiscovery = 0L
            zeroFpsCount = 0
            prevLastTs = 0L
            rediscovered = false
            discoverFailCount = 0
            rediscoverFailCount = 0
            prevTsFrames.clear()
            prevTsTime = 0L
        }

        val currentMode = fpsMode
        val discover = currentMode == 0 && fpsLayer == null && SystemClock.elapsedRealtime() >= fpsNextDiscovery

        scope.launch {
            try {
                val out = try {
                    ShizukuManager.runCommand(usageCommand(fallback, currentMode, discover), if (discover) 10_000L else 4_000L)
                } catch (e: Throwable) { "" }

                val sample = if (out.startsWith("Error")) Sample(-1, -1, -1, "Shizuku?") else parseUsage(out, currentMode, discover, fallback)

                withContext(Dispatchers.Main) {
                    ringCpu.percent = sample.cpu
                    ringGpu.percent = sample.gpu
                    showFps(sample.fps, sample.hint)
                }
            } catch (e: Throwable) {
            } finally {
                usageBusy = false
            }
        }
    }

    private fun showFps(fps: Int, hint: String) {
        val text = if (fps < 0) "--" else fps.toString()
        val color = when {
            fps >= 50 -> Color.parseColor("#7CFFB2")
            fps >= 30 -> Color.parseColor("#FFD166")
            fps >= 0 -> Color.parseColor("#FF6B8A")
            else -> Color.WHITE
        }
        tvFps.text = text
        tvFps.setTextColor(color)
        tvFpsHint.text = if (hint.isEmpty()) "FPS" else "FPS · $hint"
        tvFpsMini.text = text
        tvFpsMini.setTextColor(color)
    }

    private fun parseUsage(out: String, mode: Int, discover: Boolean, targetPkg: String): Sample {
        val lines = out.lines().map { it.trim() }
        fun block(marker: String): List<String> {
            val i = lines.indexOf(marker)
            if (i < 0) return emptyList()
            return lines.drop(i + 1).takeWhile { it !in MARKERS }
        }

        var cpu = -1
        block("CPU").firstOrNull { it.startsWith("cpu") }?.let { line ->
            val n = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
            if (n.size >= 5) {
                val total = n.take(8).sum()
                val idle = n[3] + n[4]
                if (prevCpuTotal >= 0 && total > prevCpuTotal) {
                    val dTotal = total - prevCpuTotal
                    val dIdle = idle - prevCpuIdle
                    cpu = (100 - dIdle * 100 / dTotal).toInt().coerceIn(0, 100)
                }
                prevCpuTotal = total
                prevCpuIdle = idle
            }
        }

        var gpu = -1
        val direct = block("GPUP").firstOrNull()?.let { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
        if (direct != null && direct in 0..100) gpu = direct

        if (gpu < 0) {
            val nums = block("GPUB").firstOrNull()?.split(Regex("\\s+"))?.mapNotNull { it.toLongOrNull() } ?: emptyList()
            if (nums.size >= 2 && nums[1] > 0) gpu = (nums[0] * 100 / nums[1]).toInt().coerceIn(0, 100)
        }
        if (gpu < 0) {
            var maliPct = block("GPUM").firstOrNull()?.let { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            if (maliPct != null) {
                if (maliPct > 100 && maliPct <= 255) maliPct = maliPct * 100 / 255
                if (maliPct in 0..100) gpu = maliPct
            }
        }
        if (gpu < 0) {
            var maliPct2 = block("GPUM2").firstOrNull()?.let { Regex("(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }
            if (maliPct2 != null) {
                if (maliPct2 > 100 && maliPct2 <= 255) maliPct2 = maliPct2 * 100 / 255
                if (maliPct2 in 0..100) gpu = maliPct2
            }
        }

        var fps = -1
        var hint = lastFpsHint

        if (mode == 0) {
            val layer = block("LAYER").firstOrNull()
            val pkgFound = block("PKG").firstOrNull()

            if (!layer.isNullOrEmpty() && layer != "CACHED") {
                fpsLayer = layer
                prevLastTs = 0L
                discoverFailCount = 0
            }

            if (targetPkg.isNotEmpty() && !pkgFound.isNullOrEmpty() && pkgFound != targetPkg) {
                fpsLayer = null
            }

            if (fpsLayer != null) {
                fps = parseFps(block("LAT"))

                if (fps > 0) {
                    zeroFpsCount = 0
                    rediscovered = false
                    discoverFailCount = 0
                    rediscoverFailCount = 0
                    fps = smoothFps(fps, SystemClock.elapsedRealtime())
                    hint = if (fpsHeld) "tahan" else ""
                } else if (fps == 0) {
                    // PERBAIKAN #2: lewat smoothFps dan hitung rediscover
                    fps = smoothFps(0, SystemClock.elapsedRealtime())
                    zeroFpsCount++
                    if (zeroFpsCount > 2) {
                        rediscoverFailCount++
                        if (rediscoverFailCount >= 2) {
                            hint = "time stats..."
                            fpsMode = 1
                            fpsLayer = null
                            prevTsFrames.clear()
                            prevTsTime = 0L
                            tsFailCount = 0
                            zeroFpsCount = 0
                            rediscoverFailCount = 0
                        } else {
                            hint = "cari ulang..."
                            fpsLayer = null
                            fpsNextDiscovery = 0L
                            zeroFpsCount = 0
                        }
                    } else {
                        hint = if (fpsHeld) "diam" else "tak ada frame"
                    }
                } else {
                    zeroFpsCount++
                    if (zeroFpsCount > 3) {
                        if (!rediscovered) {
                            hint = "cari ulang..."
                            fpsLayer = null
                            fpsNextDiscovery = 0L
                            zeroFpsCount = 0
                            rediscovered = true
                        } else {
                            hint = "time stats..."
                            fpsLayer = null
                            fpsMode = 1
                            prevTsFrames.clear()
                            prevTsTime = 0L
                            tsFailCount = 0
                            zeroFpsCount = 0
                            rediscovered = false
                        }
                    } else {
                        hint = "mengukur..."
                    }
                }
            } else if (discover) {
                discoverFailCount++
                if (discoverFailCount > 3) {
                    fpsMode = 1
                    fpsLayer = null
                    prevTsFrames.clear()
                    prevTsTime = 0L
                    tsFailCount = 0
                    discoverFailCount = 0
                    hint = "time stats..."
                } else {
                    hint = if (pkgFound.isNullOrEmpty()) "tak ada app" else "layer?"
                }
            }
        } else {
            val v = parseTimeStats(block("TS"), targetPkg)
            val now = SystemClock.elapsedRealtime()
            if (v == -2) {
                fpsMode = 0
                fpsLayer = null
                fpsNextDiscovery = now + 5000L
                fps = -1
                hint = "ulang..."
            } else if (v <= 0) {
                // PERBAIKAN #1: Mode 1 exit path jika stuck di 0
                tsFailCount++
                if (tsFailCount > 5) {
                    fpsMode = 0
                    fpsLayer = null
                    fpsNextDiscovery = now + 5000L
                    tsFailCount = 0
                    hint = "kembali..."
                    fps = -1
                } else {
                    fps = smoothFps(v, now)
                    hint = if (fpsHeld) "tahan" else "diam"
                }
            } else {
                tsFailCount = 0
                fps = smoothFps(v, now)
                hint = if (fpsHeld) "tahan" else ""
            }
        }

        if (discover && fpsLayer == null && fpsMode == 0) fpsNextDiscovery = SystemClock.elapsedRealtime() + 6_000L
        lastFpsHint = hint
        return Sample(cpu, gpu, fps, hint)
    }

    private fun smoothFps(raw: Int, now: Long): Int {
        fpsHeld = false
        if (raw > 0) {
            lastGoodFps = raw
            lastGoodTime = now
            return raw
        }
        if (lastGoodFps > 0 && now - lastGoodTime < 5_000L) {
            fpsHeld = true
            return lastGoodFps
        }
        return if (raw == 0 && lastGoodFps <= 0) -1 else raw
    }

    // PERBAIKAN #3: Kembalikan logika maxOf per layer, bukan sum
    private fun parseTimeStats(lines: List<String>, targetPkg: String): Int {
        val now = SystemClock.elapsedRealtime()
        val cur = HashMap<String, Long>()
        var layer: String? = null

        for (raw in lines) {
            val l = raw.trim().lowercase()
            if (l.startsWith("layername")) {
                layer = raw.substringAfter("=").trim()
            } else if (l.startsWith("totalframes") && layer != null) {
                if (targetPkg.isEmpty() || layer.contains(targetPkg, ignoreCase = true)) {
                    cur[layer] = raw.substringAfter("=").trim().toLongOrNull() ?: 0L
                }
            }
        }
        if (cur.isEmpty()) return -2

        val ignore = listOf(packageName, "systemui", "statusbar", "navigationbar", "wallpaper", "screendecor", "inputmethod")
        var bestFps = -1.0
        if (prevTsTime > 0L && now > prevTsTime) {
            val dt = (now - prevTsTime) / 1000.0
            for ((name, frames) in cur) {
                if (ignore.any { name.lowercase().contains(it) }) continue
                val before = prevTsFrames[name] ?: continue
                if (frames >= before) {
                    val layerFps = (frames - before) / dt
                    if (layerFps > bestFps) bestFps = layerFps
                }
            }
        }
        prevTsFrames = cur
        prevTsTime = now
        return if (bestFps < 0.0) -1 else Math.round(bestFps).toInt().coerceIn(0, 240)
    }

    private fun parseFps(lat: List<String>): Int {
        val rows = lat.drop(1).map { it.trim().split(Regex("\\s+")) }
        var ts: List<Long> = emptyList()
        for (col in intArrayOf(1, 2, 0)) {
            val v = rows.mapNotNull { p -> if (p.size > col) p[col].toLongOrNull() else null }
                .filter { it > 0L && it < Long.MAX_VALUE / 2 }
            if (v.size >= 2) { ts = v; break }
        }
        if (ts.size < 2) return -1

        val last = ts.maxOrNull() ?: return -1
        val stale = last == prevLastTs
        prevLastTs = last
        if (stale) return 0

        val window = ts.filter { it >= last - 1_000_000_000L }.sorted()
        if (window.size < 2) return 0
        val span = window.last() - window.first()
        if (span <= 0L) return 0
        return Math.round((window.size - 1) * 1_000_000_000.0 / span).toInt().coerceIn(0, 240)
    }

    private fun refreshPing() {
        if (pingBusy) return
        pingTick++
        if (pingTick % 3 != 1) return
        pingBusy = true
        scope.launch {
            try {
                val p = getPing()
                withContext(Dispatchers.Main) { lastPing = p }
            } catch (e: Throwable) {
            } finally {
                pingBusy = false
            }
        }
    }

    private fun formatDuration(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        else String.format(Locale.US, "%02d:%02d", m, sec)
    }

    private fun setupSwipe(target: View, opening: Boolean) {
        var startX = 0f
        var startY = 0f
        var startWindowY = 0

        target.setOnTouchListener { _, event ->
            val dx = event.rawX - startX
            val dy = event.rawY - startY
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    startWindowY = params?.y ?: 0
                }
                MotionEvent.ACTION_MOVE -> {
                    if (opening && Math.abs(dy) > dp(10) && Math.abs(dy) > Math.abs(dx)) {
                        params?.let { p ->
                            p.y = startWindowY + dy.toInt()
                            bubbleView?.let { wm.updateViewLayout(it, p) }
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val inward = if (Prefs.getSwipeDirection(this) == "right") dx else -dx
                    val wanted = if (opening) inward > dp(24) else inward < -dp(40)
                    if (wanted && Math.abs(dx) > Math.abs(dy)) setExpanded(opening)
                }
                MotionEvent.ACTION_CANCEL -> { }
            }
            true
        }
    }

    private fun setExpanded(open: Boolean) {
        panel.visibility = if (open) View.VISIBLE else View.GONE
        handle.visibility = if (open) View.GONE else View.VISIBLE
    }

    // PERBAIKAN #4: closeSettings() agar tidak crash double click
    private fun closeSettings() {
        settingsView?.let {
            try {
                wm.removeView(it)
            } catch (e: Exception) {}
        }
        settingsView = null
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
            closeSettings()
        }

        view.findViewById<Button>(R.id.btnSave).setOnClickListener {
            val rawOpacity = etOpacity.text.toString().replace(',', '.')
            val opacity = rawOpacity.toFloatOrNull()?.coerceIn(0.2f, 1.0f) ?: 0.8f
            Prefs.setBubbleOpacity(this, opacity)
            bubbleView?.alpha = opacity

            val dir = if (spinnerDir.selectedItemPosition == 1) "left" else "right"
            Prefs.setSwipeDirection(this, dir)

            (bubbleView as? LinearLayout)?.let { bv ->
                arrangeSide(bv)
                this.params?.let { p -> wm.updateViewLayout(bv, p) }
            }

            closeSettings()
        }

        wm.addView(settingsView, params)
    }

    private fun getPing(): String {
        if (ShizukuManager.checkPermission()) {
            val out = ShizukuManager.runCommand("ping -c 1 -W 1 8.8.8.8", 4_000L)
            val m = Regex("time=([0-9.]+)\\s*ms").find(out)
            if (m != null) return m.groupValues[1].substringBefore('.') + " ms"
            if (!out.startsWith("Error")) return "--"
        }

        var process: Process? = null
        return try {
            process = Runtime.getRuntime().exec("ping -c 1 -W 1 8.8.8.8")
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                return "--"
            }
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            var line: String?
            var pingTime = "--"
            while (reader.readLine().also { line = it } != null) {
                if (line!!.contains("time=")) {
                    val t = line!!.substringAfter("time=").substringBefore(" ms")
                    pingTime = t.substringBefore('.') + " ms"
                    break
                }
            }
            pingTime
        } catch (e: Exception) {
            "--"
        } finally {
            try { process?.destroy() } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateRunnable)
        bubbleView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        settingsView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        bubbleView = null
        settingsView = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private val MARKERS = setOf("CPU", "GPUP", "GPUB", "GPUM", "GPUM2", "PKG", "LAYER", "LAT", "TS", "END")
    }

    private class RingView(context: Context, private val title: String, colorHex: String) : View(context) {
        var percent = -1
            set(value) {
                field = value.coerceIn(-1, 100)
                invalidate()
            }
        private val ringColor = Color.parseColor(colorHex)
        private val bgColor = Color.parseColor("#33FFFFFF")
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val oval = RectF()

        override fun onDraw(canvas: Canvas) {
            val stroke = width * 0.08f
            oval.set(stroke, stroke, width - stroke, height - stroke)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = bgColor
            canvas.drawArc(oval, 0f, 360f, false, paint)
            if (percent > 0) {
                paint.color = ringColor
                canvas.drawArc(oval, -90f, percent * 3.6f, false, paint)
            }

            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.color = Color.WHITE
            paint.textSize = width * 0.14f
            canvas.drawText(title, width / 2f, height * 0.36f, paint)
            paint.textSize = width * 0.28f
            paint.typeface = Typeface.DEFAULT_BOLD
            canvas.drawText(if (percent < 0) "--" else "$percent%", width / 2f, height * 0.68f, paint)
            paint.typeface = Typeface.DEFAULT
        }
    }
}
