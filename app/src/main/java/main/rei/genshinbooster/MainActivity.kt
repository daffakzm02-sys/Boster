package com.rei.genshinbooster

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class MainActivity : AppCompatActivity() {

    private lateinit var tvStatus: TextView
    private lateinit var etFps: EditText
    private lateinit var etHz: EditText
    private lateinit var etRes: EditText
    private lateinit var spinnerPreset: Spinner
    private lateinit var cbDns: CheckBox
    private lateinit var cbAuto: CheckBox
    private lateinit var cbClearCache: CheckBox
    private lateinit var cbStreaming: CheckBox
    private lateinit var cbMusic: CheckBox
    private lateinit var btnBoost: Button
    private var pulse: ObjectAnimator? = null
    private var selectedWhitelist = mutableSetOf<String>()

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { updateStatus() }
    }
    private val binderListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread { updateStatus() }
    }

    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedWhitelist = Prefs.getWhitelist(this).toMutableSet()
        
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }

        val scroll = ScrollView(this).apply {
            setBackgroundResource(R.drawable.bg_gradient)
            isFillViewport = true
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(40))
        }
        scroll.addView(layout)

        fun section(title: String): LinearLayout {
            layout.addView(UiKit.sectionTitle(this, title))
            return UiKit.card(this).also { layout.addView(it) }
        }

        // Header
        layout.addView(TextView(this).apply {
            text = "GENSHIN BOOSTER"
            textSize = 26f
            letterSpacing = 0.08f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(UiKit.PURPLE_LIGHT)
        })
        layout.addView(TextView(this).apply {
            text = "Optimasi performa game lewat Shizuku"
            textSize = 13f
            setTextColor(UiKit.TEXT_MUTED)
            setPadding(0, dp(4), 0, dp(8))
        })

        // Koneksi
        val cKoneksi = section("Koneksi")
        tvStatus = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(4))
        }
        cKoneksi.addView(tvStatus)
        addButton(cKoneksi, "1. Hubungkan Shizuku") {
            when {
                !ShizukuManager.isRunning() ->
                    toast("Jalankan aplikasi Shizuku dulu (aktifkan lewat Wireless debugging).")
                ShizukuManager.checkPermission() -> updateStatus()
                else -> ShizukuManager.requestPermission(1001)
            }
        }

        // Grafik
        val cGrafik = section("Pengaturan Grafik")
        @Suppress("DEPRECATION")
        val screenHz = windowManager.defaultDisplay.refreshRate.toInt()
        val savedHz = Prefs.hz(this).takeIf { it > 0f }?.toInt() ?: screenHz
        etFps = createInput(cGrafik, "Target FPS (30/45/60)", Prefs.fps(this).toString())
        etHz = createInput(cGrafik, "Refresh Rate (60/90)", savedHz.toString())
        etRes = createInput(cGrafik, "Resolusi Render (0.6 - 1.4)", Prefs.res(this).toString())
        cGrafik.addView(UiKit.mutedLabel(this, "Preset Kualitas"))
        spinnerPreset = Spinner(this).apply {
            adapter = UiKit.darkAdapter(this@MainActivity, arrayOf("Low", "Medium", "High", "Ultra"))
            setSelection(Prefs.preset(this@MainActivity).coerceIn(0, 3))
            backgroundTintList = ColorStateList.valueOf(UiKit.PURPLE)
        }
        cGrafik.addView(spinnerPreset)

        // Pembersihan
        val cClean = section("Pembersihan & Optimasi")
        cbClearCache = addCheck(cClean, "Bersihkan SEMUA Cache Aplikasi", Prefs.clearCache(this))
        addButton(cClean, "Kelola Whitelist Aplikasi (Jangan di-Kill)") { showAppPickerDialog() }

        // Fitur tambahan
        val cFitur = section("Fitur Tambahan")
        cbDns = addCheck(cFitur, "Ping Booster (Cloudflare DNS)", Prefs.dns(this))
        cbAuto = addCheck(cFitur, "Auto-Boost saat Genshin dibuka", Prefs.isAutoBoost(this))
        addButton(cFitur, "Buka Pengaturan Aksesibilitas (aktifkan Auto-Boost)") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // Multitasking
        val cMulti = section("Mode Multitasking")
        cbStreaming = addCheck(cMulti, "Mode Stream (lindungi TikTok/YT)", Prefs.isStreamingMode(this)) {
            Prefs.setStreamingMode(this, it)
        }
        cbMusic = addCheck(cMulti, "Mode Musik Latar (lindungi Spotify/YT Music)", Prefs.isMusicMode(this)) {
            Prefs.setMusicMode(this, it)
        }

        // Jalankan
        val cRun = section("Jalankan")
        btnBoost = addButton(cRun, "Boost & Buka Genshin", primary = true) { applyBooster(launchGame = true) }
        addButton(cRun, "2. Terapkan Booster & Kill Apps") { applyBooster(launchGame = false) }
        addButton(cRun, "3. Tampilkan Monitor Suhu") {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                startForegroundServiceSafe(OverlayMonitor::class.java)
            }
        }
        addButton(cRun, "4. Reset ke Normal") {
            stopService(Intent(this, PerformanceWatchdog::class.java))
            stopService(Intent(this, OverlayMonitor::class.java))
            lifecycleScope.launch(Dispatchers.IO) {
                BoostEngine.restore(this@MainActivity)
                withContext(Dispatchers.Main) { toast("Sistem kembali normal.") }
            }
        }

        UiKit.entrance(layout)
        setContentView(scroll)

        // Didaftarkan setelah UI siap: listener sticky bisa langsung terpanggil
        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
    }

    // ---------- UI helper ----------

    private fun addButton(
        parent: LinearLayout, text: String, primary: Boolean = false, onClick: () -> Unit
    ): Button {
        val b = if (primary) UiKit.primaryButton(this, text, onClick)
        else UiKit.secondaryButton(this, text, onClick)
        parent.addView(b)
        return b
    }

    private fun addCheck(
        parent: LinearLayout, text: String, checked: Boolean, onChange: ((Boolean) -> Unit)? = null
    ): CheckBox {
        val cb = CheckBox(this).apply {
            this.text = text
            isChecked = checked
        }
        UiKit.styleCheckBox(cb)
        if (onChange != null) cb.setOnCheckedChangeListener { _, c -> onChange(c) }
        parent.addView(cb)
        return cb
    }

    private fun createInput(parent: LinearLayout, label: String, def: String): EditText {
        parent.addView(UiKit.mutedLabel(this, label))
        val et = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(def)
        }
        UiKit.styleEdit(et)
        parent.addView(et)
        return et
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun startForegroundServiceSafe(cls: Class<*>) {
        try {
            ContextCompat.startForegroundService(this, Intent(this, cls))
        } catch (e: Exception) {
            toast("Gagal menjalankan layanan: ${e.message}")
        }
    }

    private fun updateStatus() {
        if (!::tvStatus.isInitialized) return
        when {
            !ShizukuManager.isRunning() -> {
                tvStatus.text = "● Shizuku belum berjalan"
                tvStatus.setTextColor(Color.parseColor("#FF6B8A"))
            }
            ShizukuManager.checkPermission() -> {
                tvStatus.text = "● Shizuku terhubung"
                tvStatus.setTextColor(Color.parseColor("#7CFFB2"))
            }
            else -> {
                tvStatus.text = "● Shizuku berjalan, izin belum diberikan"
                tvStatus.setTextColor(Color.parseColor("#FFD166"))
            }
        }
    }

    // ---------- Lifecycle ----------

    override fun onResume() {
        super.onResume()
        updateStatus()
        pulse = ObjectAnimator.ofFloat(btnBoost, View.ALPHA, 1f, 0.78f).apply {
            duration = 1100
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    override fun onPause() {
        pulse?.cancel()
        btnBoost.alpha = 1f
        super.onPause()
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        super.onDestroy()
    }

    // ---------- Aksi ----------

    private fun showAppPickerDialog() {
        toast("Memuat daftar aplikasi...")
        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val userApps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }
                .sortedBy { pm.getApplicationLabel(it).toString() }
            val appNames = userApps.map { pm.getApplicationLabel(it).toString() }.toTypedArray()
            val packageNames = userApps.map { it.packageName }.toTypedArray()
            val checked = BooleanArray(userApps.size) { selectedWhitelist.contains(packageNames[it]) }

            withContext(Dispatchers.Main) {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Pilih Aplikasi yang Tidak Boleh di-Kill")
                    .setMultiChoiceItems(appNames, checked) { _, which, isChecked ->
                        if (isChecked) selectedWhitelist.add(packageNames[which])
                        else selectedWhitelist.remove(packageNames[which])
                    }
                    .setPositiveButton("Simpan") { _, _ ->
                        Prefs.saveWhitelist(this@MainActivity, selectedWhitelist)
                        toast("${selectedWhitelist.size} aplikasi dilindungi.")
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }
    }

    private fun saveInputs() {
        val fps = (etFps.text.toString().toIntOrNull() ?: 60).coerceIn(15, 120)
        val hz = (etHz.text.toString().toFloatOrNull() ?: 60f).coerceIn(30f, 144f)
        val res = (etRes.text.toString().toFloatOrNull() ?: 0.7f).coerceIn(0.5f, 1.5f)
        Prefs.saveSettings(
            this, fps, hz, res, spinnerPreset.selectedItemPosition,
            cbClearCache.isChecked, cbDns.isChecked, cbAuto.isChecked
        )
    }

    private fun applyBooster(launchGame: Boolean) {
        if (!ShizukuManager.checkPermission()) {
            toast("Hubungkan Shizuku dulu!")
            return
        }
        saveInputs()
        toast("Memproses booster...")
        
        lifecycleScope.launch(Dispatchers.IO) {
            val msg = BoostEngine.boost(this@MainActivity)
            
            withContext(Dispatchers.Main) {
                startForegroundServiceSafe(PerformanceWatchdog::class.java)
                
                // UBAH TOAST MENJADI ALERTDIALOG AGAR TIDAK TERPOTONG
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Hasil Booster")
                    .setMessage(msg)
                    .setPositiveButton("OK") { _, _ ->
                        if (launchGame) {
                            val i = packageManager.getLaunchIntentForPackage(BoostEngine.GENSHIN)
                            if (i != null) startActivity(i) 
                            else toast("Genshin Impact belum terpasang.")
                        }
                    }
                    .setCancelable(false)
                    .show()
            }
        }
    }
}
