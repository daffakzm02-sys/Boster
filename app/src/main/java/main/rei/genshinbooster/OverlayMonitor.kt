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

/**
 * Panel monitor ala panel game: cincin CPU/GPU, durasi sesi, baterai, tab mode,
 * dan deretan tombol cepat. Dibuka dengan menggeser pegangan di tepi layar.
 */
class OverlayMonitor : Service() {
    private lateinit var wm: WindowManager
    private var bubbleView: View? = null
    private var settingsView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var panel: LinearLayout
    private lateinit var handle: View
    private lateinit var ringCpu: RingView
    private lateinit var ringGpu: RingView
    private lateinit var tvDuration: TextView
    private lateinit var tvBattery: TextView
    private lateinit var tvInfo: TextView
    private val tabs = LinkedHashMap<String, TextView>()
    private lateinit var tileWa: Tile
    private lateinit var tileDnd: Tile
    private lateinit var tileBright: Tile
    private lateinit var tileBoost: Tile

    private var isWaActive = false
    private var activeGamePkg: String? = null
    private val sessionStart = SystemClock.elapsedRealtime()
    private var pendingMode: String? = null
    private var modeBusy = false
    private var usageBusy = false
    private var pingBusy = false
    private var lastPing = "--"
    private var prevCpuTotal = -1L
    private var prevCpuIdle = 0L

    private val updateRunnable = object : Runnable {
        override fun run() {
            val cpuTemp = HardwareMonitor.getCpuTemperature()
            val batTemp = HardwareMonitor.getBatteryTemperature(this@OverlayMonitor)
            val ram = HardwareMonitor.getAvailableRamMB(this@OverlayMonitor)
            val battery = (getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

            tvBattery.text = "$battery%"
            tvDuration.text = formatDuration(SystemClock.elapsedRealtime() - sessionStart)
            val cpuTxt = if (cpuTemp > 0f) "CPU ${cpuTemp.toInt()}°C · " else ""
            tvInfo.text = "$cpuTxt🔋 ${batTemp.toInt()}°C · 🧠 ${ram} MB · 📶 $lastPing"
            updateModeTabsUI()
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

        // Pegangan tipis di tepi layar
        handle = View(this).apply { background = box("#CCC77DFF", 4) }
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
        val btnClose = label("✕", 18f).apply { setPadding(dp(8), 0, dp(6), 0) }
        header.addView(btnSettings)
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(btnClose)
        panel.addView(header)

        // Baris atas: durasi | CPU | GPU | baterai
        ringCpu = RingView(this, "CPU", "#4DE8C2")
        ringGpu = RingView(this, "GPU", "#C77DFF")
        tvDuration = label("00:00", 20f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER }
        tvBattery = label("--%", 20f).apply { typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER }

        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        left.addView(tvDuration)
        left.addView(small("Durasi sesi"))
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

        // Tab mode
        val modeRow = LinearLayout(this)
        for ((key, name) in listOf("hemat" to "Normal", "seimbang" to "Seimbang", "boost" to "BOOST")) {
            val tv = TextView(this).apply {
                text = name
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
            }
            tv.setOnClickListener { selectMode(key) }
            tabs[key] = tv
            modeRow.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        panel.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        updateModeTabsUI()

        // Deretan tombol cepat
        tileWa = makeTile("💬", "WA") { toggleWa() }
        tileDnd = makeTile("🔕", "Blokir notifikasi") { toggleDnd() }
        tileBright = makeTile("🔆", "Kunci kecerahan") { toggleBrightLock() }
        tileBoost = makeTile("⚡", "Boost ulang") { selectMode("boost") }
        val tilesRow = LinearLayout(this)
        for (t in listOf(tileWa, tileDnd, tileBright, tileBoost)) {
            tilesRow.addView(t.root, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        panel.addView(tilesRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { y = dp(8) }

        root.alpha = Prefs.getBubbleOpacity(this)
        arrangeSide(root)
        wm.addView(root, params)

        setupSwipe(handle, opening = true)
        setupSwipe(panel, opening = false)

        btnClose.setOnClickListener { stopSelf() }
        btnSettings.setOnClickListener { showSettingsOverlay() }

        updateWaButtonUI()
        handler.post(updateRunnable)
    }

    // "Geser Kanan" = panel di tepi kiri, "Geser Kiri" = panel di tepi kanan
    private fun arrangeSide(root: LinearLayout) {
        val onLeft = Prefs.getSwipeDirection(this) == "right"
        root.removeAllViews()
        val handleParams = LinearLayout.LayoutParams(dp(14), dp(80))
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

    // ---------- Mode (Normal / Seimbang / BOOST) ----------

    private fun updateModeTabsUI() {
        val mode = pendingMode ?: (Prefs.getString(this, "boost_mode") ?: "hemat")
        for ((key, tv) in tabs) {
            val selected = key == mode
            tv.background = if (selected) {
                GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.parseColor("#2BB5A0"), Color.parseColor("#7B2CBF"))
                ).apply { cornerRadius = dp(12).toFloat() }
            } else box("#26FFFFFF", 12)
            tv.setTextColor(if (selected) Color.WHITE else Color.parseColor("#B8AED0"))
            tv.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun selectMode(mode: String) {
        val pkg = activeGamePkg ?: Prefs.selectedGame(this)
        if (pkg.isEmpty()) { toast("Pilih game dulu di aplikasi."); return }
        if (modeBusy) { toast("Masih memproses..."); return }
        modeBusy = true
        pendingMode = mode
        updateModeTabsUI()
        toast("Menerapkan mode...")
        scope.launch {
            val msg = try {
                BoostEngine.applyMode(this@OverlayMonitor, pkg, mode)
            } catch (e: Throwable) { "Gagal: ${e.message}" }
            withContext(Dispatchers.Main) {
                modeBusy = false
                pendingMode = null
                updateModeTabsUI()
                updateWaButtonUI()
                toast(msg)
            }
        }
    }

    // ---------- Tombol cepat: WhatsApp, Blokir notifikasi, Kunci kecerahan ----------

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

    // Nilai asli disimpan di Prefs agar bisa dipulihkan walau layanan berhenti tiba-tiba
    private fun toggleDnd() {
        val turnOn = Prefs.getString(this, "ov_dnd_orig").isNullOrEmpty()
        scope.launch {
            if (turnOn) {
                val cur = ShizukuManager.runCommand("settings get global zen_mode", 8_000L).trim()
                Prefs.putString(this@OverlayMonitor, "ov_dnd_orig", if (cur.toIntOrNull() != null) cur else "0")
                ShizukuManager.runCommand("cmd notification set_dnd priority", 8_000L)
            } else {
                restoreDnd()
            }
            withContext(Dispatchers.Main) { setTileActive(tileDnd, turnOn) }
        }
    }

    private fun restoreDnd() {
        val mode = when (Prefs.getString(this, "ov_dnd_orig")) {
            "1" -> "priority"
            "2" -> "none"
            "3" -> "alarms"
            else -> "off"
        }
        ShizukuManager.runCommand("cmd notification set_dnd $mode", 8_000L)
        Prefs.putString(this, "ov_dnd_orig", "")
    }

    // Mengunci kecerahan = mematikan kecerahan otomatis, level saat ini dipertahankan
    private fun toggleBrightLock() {
        val turnOn = Prefs.getString(this, "ov_bri_orig").isNullOrEmpty()
        scope.launch {
            if (turnOn) {
                val cur = ShizukuManager.runCommand("settings get system screen_brightness_mode", 8_000L).trim()
                Prefs.putString(this@OverlayMonitor, "ov_bri_orig", if (cur == "0" || cur == "1") cur else "1")
                ShizukuManager.runCommand("settings put system screen_brightness_mode 0", 8_000L)
            } else {
                restoreBrightness()
            }
            withContext(Dispatchers.Main) { setTileActive(tileBright, turnOn) }
        }
    }

    private fun restoreBrightness() {
        val orig = Prefs.getString(this, "ov_bri_orig")
        if (orig == "0" || orig == "1") {
            ShizukuManager.runCommand("settings put system screen_brightness_mode $orig", 8_000L)
        }
        Prefs.putString(this, "ov_bri_orig", "")
    }

    /** Jika sesi sebelumnya berhenti tiba-tiba, kembalikan Jangan Ganggu dan kecerahan otomatis. */
    private fun recoverLeftovers() {
        scope.launch {
            if (!Prefs.getString(this@OverlayMonitor, "ov_dnd_orig").isNullOrEmpty()) restoreDnd()
            if (!Prefs.getString(this@OverlayMonitor, "ov_bri_orig").isNullOrEmpty()) restoreBrightness()
        }
    }

    // ---------- Data CPU / GPU / ping ----------

    private fun refreshUsage() {
        if (usageBusy) return
        usageBusy = true
        scope.launch {
            val out = try { ShizukuManager.runCommand(USAGE_CMD, 5_000L) } catch (e: Throwable) { "" }
            val (cpu, gpu) = if (out.startsWith("Error")) Pair(-1, -1) else parseUsage(out)
            withContext(Dispatchers.Main) {
                ringCpu.percent = cpu
                ringGpu.percent = gpu
                usageBusy = false
            }
        }
    }

    // Dibaca lewat Shizuku karena /proc/stat dan sensor GPU diblokir untuk aplikasi biasa
    private fun parseUsage(out: String): Pair<Int, Int> {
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
        return Pair(cpu, gpu)
    }

    private fun refreshPing() {
        if (pingBusy) return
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

        // Kembalikan Jangan Ganggu / kecerahan otomatis jika masih dinyalakan dari panel
        val needDnd = !Prefs.getString(this, "ov_dnd_orig").isNullOrEmpty()
        val needBri = !Prefs.getString(this, "ov_bri_orig").isNullOrEmpty()
        if (needDnd || needBri) {
            CoroutineScope(Dispatchers.IO).launch {
                if (needDnd) restoreDnd()
                if (needBri) restoreBrightness()
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private val MARKERS = setOf("CPU", "GPUP", "GPUB", "END")
        private const val USAGE_CMD =
            "echo CPU; head -n 1 /proc/stat; " +
            "echo GPUP; cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage 2>/dev/null; " +
            "echo GPUB; cat /sys/class/kgsl/kgsl-3d0/gpubusy 2>/dev/null; echo END"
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
