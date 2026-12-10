package com.rei.genshinbooster

import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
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
import java.io.File
import java.io.InputStreamReader
import java.util.Locale

/**
 * Panel monitor: FPS, cincin CPU/GPU, baterai, dan tombol cepat.
 * Dibuka dengan menggeser pegangan di tepi layar. Saat panel tertutup,
 * angka FPS kecil tetap terlihat di atas pegangan.
 */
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
    private lateinit var tileDiag: Tile
    private var diagBusy = false

    private var isWaActive = false
    private var activeGamePkg: String? = null
    private val sessionStart = SystemClock.elapsedRealtime()
    private var boostBusy = false
    private var usageBusy = false
    private var pingBusy = false
    private var lastPing = "--"
    private var prevCpuTotal = -1L
    private var prevCpuIdle = 0L

    // Cache nama layer game di SurfaceFlinger agar tidak dicari ulang tiap pembacaan
    private var fpsLayer: String? = null
    private var prevLastTs = 0L
    private var fpsNextDiscovery = 0L
    private var lastFpsHint = ""
    private var fpsMode = 0                       // 0 = SurfaceFlinger --latency, 1 = TimeStats (cadangan)
    private var prevTsFrames = HashMap<String, Long>()
    private var prevTsTime = 0L
    private var lastGoodFps = -1
    private var lastGoodTime = 0L
    private var fpsHeld = false
    private var pingTick = 0

    private val updateRunnable = object : Runnable {
        override fun run() {
            val cpuTemp = HardwareMonitor.getCpuTemperature()
            val batTemp = HardwareMonitor.getBatteryTemperature(this@OverlayMonitor)
            val ram = HardwareMonitor.getAvailableRamMB(this@OverlayMonitor)
            val battery = (getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

            tvBattery.text = "$battery%"
            val cpuTxt = if (cpuTemp > 0f) "CPU ${cpuTemp.toInt()}°C · " else ""
            tvInfo.text = "⏱ ${formatDuration(SystemClock.elapsedRealtime() - sessionStart)} · $cpuTxt🔋 ${batTemp.toInt()}°C · 🧠 ${ram} MB · 📶 $lastPing"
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
        activeGamePkg = intent?.getStringExtra("GAME_PKG")

        val n = Notif.status(this, "Monitor Aktif", "Panel monitor berjalan")
        ServiceCompat.startForeground(this, Notif.ID_OVERLAY, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) {
            showOverlay()
            recoverLeftovers()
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

    // ---------- Tombol cepat (tile) ----------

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

    // ---------- Susunan panel ----------

    private fun showOverlay() {
        val root = LinearLayout(this)
        bubbleView = root

        // Pegangan di tepi layar: angka FPS kecil di atas, batang geser di bawah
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

        // Header
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val btnSettings = label("⚙", 20f).apply { setPadding(dp(6), 0, dp(6), 0) }
        val title = label("MONITOR", 12f).apply { gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD }
        header.addView(View(this), LinearLayout.LayoutParams(dp(32), 1))   // penyeimbang agar judul tetap di tengah
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(btnSettings)
        panel.addView(header)

        // Baris atas: FPS | CPU | GPU | baterai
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

        // Tombol cepat
        tileWa = makeTile("💬", "WA") { toggleWa() }
        tileBoost = makeTile("⚡", "Boost ulang") { reBoost() }
        tileDiag = makeTile("🧪", "Diagnosa FPS") { runFpsDiagnosis() }
        val tilesRow = LinearLayout(this)
        for (t in listOf(tileWa, tileBoost, tileDiag)) {
            tilesRow.addView(t.root, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        panel.addView(tilesRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // Info ringkas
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

    // "Geser Kanan" = panel di tepi kiri, "Geser Kiri" = panel di tepi kanan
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

    // ---------- Tombol cepat: WhatsApp dan Boost ulang ----------

    private fun toggleWa() {
        val nowActive = Prefs.getString(this, "wa_state") != "active"
        Prefs.putString(this, "wa_state", if (nowActive) "active" else "frozen")
        updateWaButtonUI()
        toast(if (nowActive) "Menghidupkan WhatsApp..." else "Membekukan WhatsApp...")
        scope.launch { ShizukuManager.setWhatsAppState(this@OverlayMonitor, nowActive) }
    }

    private fun updateWaButtonUI() {
        when (Prefs.getString(this, "wa_state")) {
            "active" -> { isWaActive = true; tileWa.label.text = "WA aktif"; setTileActive(tileWa, true, "#25D366") }
            "frozen" -> { isWaActive = false; tileWa.label.text = "WA beku"; setTileActive(tileWa, false) }
            else -> { isWaActive = false; tileWa.label.text = "WA normal"; setTileActive(tileWa, false) }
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
                updateWaButtonUI()
                toast(msg)
            }
        }
    }

    /**
     * Fitur Jangan Ganggu dan Kunci kecerahan sudah dihapus dari panel.
     * Bagian ini hanya memulihkan sisa pengaturan jika versi lama sempat mengubahnya.
     */
    private fun recoverLeftovers() {
        scope.launch {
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
        }
    }

    // ---------- Data CPU / GPU / FPS / ping ----------

    private fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private data class Sample(val cpu: Int, val gpu: Int, val fps: Int, val hint: String)

    // Satu perintah shell untuk semua data agar hanya ada satu proses tiap 2 detik.
    // Pencarian aplikasi di layar dan layar game (lebih berat) hanya dilakukan saat belum ada layer tersimpan.
    private fun usageCommand(fallbackPkg: String?, discover: Boolean): String {
        val base = "echo CPU; head -n 1 /proc/stat; " +
            "echo GPUP; cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage 2>/dev/null; " +
            "echo GPUB; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; "
        if (fpsMode == 1) {
            return base + "dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1; " +
                "echo TS; dumpsys SurfaceFlinger --timestats -dump -maxlayers 50; echo END"
        }
        val cached = fpsLayer
        if (!discover) {
            return if (cached != null) {
                base + "echo LAYER; echo CACHED; echo LAT; dumpsys SurfaceFlinger --latency ${shQuote(cached)}; echo END"
            } else base + "echo END"
        }
        val fb = (fallbackPkg ?: "").replace("'", "")
        val find =
            // Aplikasi yang sedang di layar (bukan game yang dipilih di aplikasi), cadangan: game terpilih
            "F=\$(dumpsys window 2>/dev/null | grep -m1 mCurrentFocus); " +
            "P=\$(echo \"\$F\" | sed -n 's/.* \\([A-Za-z0-9_.]*\\)\\/.*/\\1/p'); " +
            "[ -z \"\$P\" ] && P='$fb'; " +
            "if [ -n \"\$P\" ]; then " +
                "L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -vi background | grep -i surfaceview | head -n 1); " +
                "[ -z \"\$L\" ] && L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -vi background | head -n 1); " +
            "fi; " +
            "echo PKG; echo \"\$P\"; echo LAYER; echo \"\$L\"; echo LAT; [ -n \"\$L\" ] && dumpsys SurfaceFlinger --latency \"\$L\"; "
        return base + find + "echo END"
    }

    private fun refreshUsage() {
        if (usageBusy) return
        usageBusy = true
        val fallback = activeGamePkg ?: Prefs.selectedGame(this)
        val discover = fpsMode == 0 && fpsLayer == null && SystemClock.elapsedRealtime() >= fpsNextDiscovery
        scope.launch {
            val out = try {
                ShizukuManager.runCommand(usageCommand(fallback, discover), if (discover) 10_000L else 4_000L)
            } catch (e: Throwable) { "" }
            val sample = if (out.startsWith("Error")) Sample(-1, -1, -1, "Shizuku?") else parseUsage(out, discover)
            withContext(Dispatchers.Main) {
                ringCpu.percent = sample.cpu
                ringGpu.percent = sample.gpu
                showFps(sample.fps, sample.hint)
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

    // Dibaca lewat Shizuku karena /proc/stat, sensor GPU, dan SurfaceFlinger diblokir untuk aplikasi biasa
    private fun parseUsage(out: String, discover: Boolean): Sample {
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

        var fps = -1
        var hint = lastFpsHint
        if (!out.contains("END")) {
            hint = "lambat"          // perintah terpotong batas waktu
        } else if (fpsMode == 1) {
            // Cadangan: hitung dari selisih jumlah frame tiap layer (TimeStats SurfaceFlinger)
            val v = parseTimeStats(block("TS"))
            val now = SystemClock.elapsedRealtime()
            fps = when {
                v >= 0 -> smoothFps(v, now)
                v == -1 -> smoothFps(-1, now)
                else -> -1
            }
            hint = when {
                v == -2 -> "timestats?"
                fpsHeld -> "tahan"
                fps >= 0 -> ""
                v == 0 -> "tak ada frame"
                else -> "mengukur"
            }
        } else {
            val layer = block("LAYER").firstOrNull()
            val pkgFound = block("PKG").firstOrNull()
            if (!layer.isNullOrEmpty() && layer != "CACHED") {
                fpsLayer = layer
                prevLastTs = 0L
            }
            if (fpsLayer != null) {
                fps = parseFps(block("LAT"))
                if (fps < 0) {
                    // Layer ada tapi ROM tidak memberi data frame: pindah ke cara TimeStats
                    hint = "data?"
                    fpsLayer = null
                    fpsMode = 1
                    prevTsTime = 0L
                    prevTsFrames.clear()
                } else {
                    fps = smoothFps(fps, SystemClock.elapsedRealtime())
                    hint = if (fpsHeld) "tahan" else if (fps < 0) "tak ada frame" else ""
                }
            } else if (discover) {
                hint = if (pkgFound.isNullOrEmpty()) "tak ada app" else "layer?"
            }
        }
        if (discover && fpsLayer == null && fpsMode == 0) fpsNextDiscovery = SystemClock.elapsedRealtime() + 6_000L
        lastFpsHint = hint
        return Sample(cpu, gpu, fps, hint)
    }

    /**
     * Angka 0 atau kosong sesaat sering hanya jeda data (daftar layer berubah, statistik direset),
     * bukan game yang benar-benar berhenti. Tahan nilai terakhir yang valid selama 7 detik.
     */
    private fun smoothFps(raw: Int, now: Long): Int {
        fpsHeld = false
        if (raw > 0) {
            lastGoodFps = raw
            lastGoodTime = now
            return raw
        }
        if (lastGoodFps > 0 && now - lastGoodTime < 7_000L) {
            fpsHeld = true
            return lastGoodFps
        }
        // Belum pernah ada angka valid: 0 di sini kemungkinan besar berarti layer game tidak terbaca,
        // bukan game yang berhenti. Tampilkan "--" daripada angka 0 yang menyesatkan.
        return if (raw == 0 && lastGoodFps <= 0) -1 else raw
    }

    /**
     * Keluaran `dumpsys SurfaceFlinger --timestats -dump` memuat "layerName = ..." dan "totalFrames = N" tiap layer.
     * FPS = selisih totalFrames antar dua pembacaan dibagi selisih waktu, diambil dari layer tersibuk
     * (game). Mengembalikan -2 jika tidak ada layer sama sekali, -1 untuk pembacaan pertama.
     */
    private fun parseTimeStats(lines: List<String>): Int {
        val now = SystemClock.elapsedRealtime()
        val layerRe = Regex("^layerName\\s*=\\s*(.+)$")
        val framesRe = Regex("^totalFrames\\s*=\\s*(\\d+)")
        val cur = HashMap<String, Long>()
        var layer: String? = null
        for (raw in lines) {
            val l = raw.trim()
            val m1 = layerRe.find(l)
            if (m1 != null) { layer = m1.groupValues[1].trim(); continue }
            val m2 = framesRe.find(l)
            if (m2 != null && layer != null) {
                cur[layer] = m2.groupValues[1].toLongOrNull() ?: continue
            }
        }
        if (cur.isEmpty()) return -2

        val ignore = listOf(packageName, "systemui", "StatusBar", "NavigationBar", "Wallpaper", "ScreenDecor", "InputMethod")
        var best = -1.0
        if (prevTsTime > 0L && now > prevTsTime) {
            val dt = (now - prevTsTime) / 1000.0
            for ((name, frames) in cur) {
                if (ignore.any { name.contains(it, ignoreCase = true) }) continue
                val before = prevTsFrames[name] ?: continue
                if (frames >= before) best = Math.max(best, (frames - before) / dt)
            }
        }
        prevTsFrames = cur
        prevTsTime = now
        return if (best < 0.0) -1 else Math.round(best).toInt().coerceIn(0, 240)
    }

    /**
     * Keluaran `dumpsys SurfaceFlinger --latency`: baris pertama periode refresh, lalu hingga 127 baris
     * "diinginkan, ditampilkan, siap" dalam nanodetik. Kolom "ditampilkan" dipakai; jika kosong, kolom lain.
     * FPS = jumlah frame dalam 1 detik terakhir.
     */
    private fun parseFps(lat: List<String>): Int {
        val rows = lat.drop(1).map { it.trim().split(Regex("\\s+")) }
        var ts: List<Long> = emptyList()
        for (col in intArrayOf(1, 2, 0)) {
            val v = rows.mapNotNull { p -> if (p.size > col) p[col].toLongOrNull() else null }
                .filter { it > 0L && it < Long.MAX_VALUE / 2 }
            if (v.size >= 2) { ts = v; break }
        }
        if (ts.size < 2) return -1

        val last = ts.max()
        val stale = last == prevLastTs      // tidak ada frame baru sejak pembacaan lalu
        prevLastTs = last
        if (stale) return 0

        val window = ts.filter { it >= last - 1_000_000_000L }.sorted()
        if (window.size < 2) return 0
        val span = window.last() - window.first()
        if (span <= 0L) return 0
        return Math.round((window.size - 1) * 1_000_000_000.0 / span).toInt().coerceIn(0, 240)
    }

    // ---------- Diagnosa FPS: kumpulkan data mentah lalu salin ke clipboard ----------

    private fun diagCommand(fallbackPkg: String): String =
        "echo '== ANDROID'; getprop ro.build.version.release; getprop ro.build.version.sdk; getprop ro.product.model; " +
        "echo '== FOCUS'; F=\$(dumpsys window 2>/dev/null | grep -m1 mCurrentFocus); echo \"\$F\"; " +
        "P=\$(echo \"\$F\" | sed -n 's/.* \\([A-Za-z0-9_.]*\\)\\/.*/\\1/p'); [ -z \"\$P\" ] && P='$fallbackPkg'; echo \"PKG=\$P\"; " +
        "echo '== LAYERS milik PKG'; dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | head -n 10; " +
        "L=\$(dumpsys SurfaceFlinger --list 2>/dev/null | grep -F \"\$P\" | grep -vi background | grep -i surfaceview | head -n 1); " +
        "echo '== LATENCY'; echo \"LAYER=\$L\"; [ -n \"\$L\" ] && dumpsys SurfaceFlinger --latency \"\$L\" 2>&1 | head -n 12; " +
        "echo '== TIMESTATS A'; dumpsys SurfaceFlinger --timestats -enable >/dev/null 2>&1; " +
        "dumpsys SurfaceFlinger --timestats -dump -maxlayers 50 2>&1 | grep -E 'layerName|totalFrames|statsStart|statsEnd' | head -n 80; " +
        "sleep 2; echo '== TIMESTATS B (2 detik kemudian)'; " +
        "dumpsys SurfaceFlinger --timestats -dump -maxlayers 50 2>&1 | grep -E 'layerName|totalFrames' | head -n 80; echo END"

    private fun runFpsDiagnosis() {
        if (diagBusy) { toast("Masih mengambil data..."); return }
        if (!ShizukuManager.checkPermission()) { toast("Shizuku belum terhubung."); return }
        diagBusy = true
        toast("Mengambil data diagnosa (sekitar 5 detik)...")
        val fallback = (activeGamePkg ?: Prefs.selectedGame(this)).replace("'", "")
        scope.launch {
            val out = try {
                ShizukuManager.runCommand(diagCommand(fallback), 25_000L)
            } catch (e: Throwable) { "Error: ${e.message}" }
            val text = out.take(12_000)
            try { File(getExternalFilesDir(null), "fps_diagnosa.txt").writeText(text) } catch (e: Exception) { }
            withContext(Dispatchers.Main) {
                diagBusy = false
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("diagnosa-fps", text))
                    toast("Diagnosa disalin. Tempel ke chat.")
                } catch (e: Exception) { toast("Gagal menyalin: ${e.message}") }
            }
        }
    }

    private fun refreshPing() {
        if (pingBusy) return
        pingTick++
        if (pingTick % 3 != 1) return      // cukup tiap ~6 detik
        pingBusy = true
        scope.launch {
            val p = getPing()
            withContext(Dispatchers.Main) { lastPing = p; pingBusy = false }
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

    // ---------- Geser buka/tutup ----------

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
                    // Geser vertikal pada pegangan = pindah posisi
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
            }
            true
        }
    }

    private fun setExpanded(open: Boolean) {
        panel.visibility = if (open) View.VISIBLE else View.GONE
        handle.visibility = if (open) View.GONE else View.VISIBLE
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

            (bubbleView as? LinearLayout)?.let { bv ->
                arrangeSide(bv)
                this.params?.let { p -> wm.updateViewLayout(bv, p) }
            }

            wm.removeView(settingsView)
            settingsView = null
        }

        wm.addView(settingsView, params)
    }

    private fun getPing(): String {
        if (ShizukuManager.checkPermission()) {
            val out = ShizukuManager.runCommand("ping -c 1 -W 1 8.8.8.8", 4_000L)
            val m = Regex("time=([0-9.]+)\\s*ms").find(out)
            if (m != null) return m.groupValues[1].substringBefore('.') + " ms"
            if (!out.startsWith("Error")) return "--"      // ping jalan, tapi tidak ada balasan
        }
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
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private val MARKERS = setOf("CPU", "GPUP", "GPUB", "PKG", "LAYER", "LAT", "TS", "END")
    }

    /** Cincin persentase. percent < 0 berarti belum ada data ("--"). */
    private class RingView(context: Context, private val title: String, colorHex: String) : View(context) {
        var percent = -1
            set(value) {
                field = value.coerceIn(-1, 100)
                invalidate()
            }
        private val ringColor = Color.parseColor(colorHex)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val oval = RectF()

        override fun onDraw(canvas: Canvas) {
            val stroke = width * 0.08f
            oval.set(stroke, stroke, width - stroke, height - stroke)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = Color.parseColor("#33FFFFFF")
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
