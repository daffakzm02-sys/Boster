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
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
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
    private lateinit var tvGpuInfo: TextView
    private lateinit var etHz: EditText
    private lateinit var spinnerRenderer: Spinner
    private lateinit var rendererGroup: LinearLayout
    private lateinit var gameBar: LinearLayout
    private lateinit var cbDns: CheckBox
    private lateinit var cbAuto: CheckBox
    private lateinit var cbClearCache: CheckBox
    private lateinit var cbStreaming: CheckBox
    private lateinit var cbMusic: CheckBox
    private lateinit var cbFreezeBloat: CheckBox
    private lateinit var cbThermal: CheckBox
    private lateinit var btnLaunch: Button
    
    private var pulse: ObjectAnimator? = null
    private var busy = false
    private var selectedWhitelist = mutableSetOf<String>()

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> runOnUiThread { updateStatus() } }
    private val binderListener = Shizuku.OnBinderReceivedListener { runOnUiThread { updateStatus() } }

    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val splash = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0F0620"))
            val icon = ImageView(this@MainActivity).apply {
                setImageResource(R.mipmap.ic_launcher)
                layoutParams = LinearLayout.LayoutParams(200, 200)
            }
            addView(icon)
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.app_name).uppercase()
                gravity = Gravity.CENTER
                setTextColor(UiKit.PURPLE_LIGHT)
                textSize = 20f
                setPadding(0, 24, 0, 0)
            })
        }
        setContentView(splash)

        Handler(Looper.getMainLooper()).postDelayed({ initMainUI() }, 1000)
    }

    private fun initMainUI() {
        selectedWhitelist = Prefs.getWhitelist(this).toMutableSet()
        initDefaultGames()

        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2001)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_gradient)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(8))
        }
        header.addView(TextView(this).apply {
            text = getString(R.string.app_name).uppercase()
            textSize = 24f; letterSpacing = 0.08f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(UiKit.PURPLE_LIGHT)
        })
        header.addView(TextView(this).apply {
            text = "Pilih game, atur booster, lalu buka"
            textSize = 13f; setTextColor(UiKit.TEXT_MUTED); setPadding(0, dp(2), 0, dp(12))
        })
        gameBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        header.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(gameBar)
        })
        header.addView(TextView(this).apply {
            text = "Tekan lama sebuah game untuk menghapusnya dari daftar"
            textSize = 11f; setTextColor(UiKit.TEXT_MUTED); setPadding(0, dp(6), 0, 0)
        })
        root.addView(header)

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(24))
        }
        scroll.addView(layout)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        fun section(title: String): LinearLayout {
            layout.addView(UiKit.sectionTitle(this, title))
            return UiKit.card(this).also { layout.addView(it) }
        }

        val cKoneksi = section("Koneksi")
        tvStatus = TextView(this).apply { textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, 0, 0, dp(4)) }
        cKoneksi.addView(tvStatus)
        addButton(cKoneksi, "Hubungkan Shizuku") {
            when {
                !ShizukuManager.isRunning() -> toast("Jalankan aplikasi Shizuku dulu (aktifkan lewat Wireless debugging).")
                ShizukuManager.checkPermission() -> updateStatus()
                else -> ShizukuManager.requestPermission(1001)
            }
        }

        val cSistem = section("Pengaturan Sistem")
        @Suppress("DEPRECATION")
        val screenHz = windowManager.defaultDisplay.refreshRate.toInt()
        val savedHz = Prefs.hz(this).takeIf { it > 0f }?.toInt() ?: screenHz
        etHz = createInput(cSistem, "Refresh Rate Layar (60/90)", savedHz.toString())

        rendererGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        rendererGroup.addView(UiKit.sectionTitle(this, "Renderer Sistem (Khusus Genshin)"))
        val cRender = UiKit.card(this)
        rendererGroup.addView(cRender)
        layout.addView(rendererGroup)
        cRender.addView(UiKit.mutedLabel(this, "Renderer (eksperimental)"))
        spinnerRenderer = Spinner(this).apply {
            adapter = UiKit.darkAdapter(this@MainActivity, arrayOf("OpenGL (Aman & Stabil)", "Vulkan (Eksperimental & Berisiko)"))
            setSelection(if (Prefs.renderer(this@MainActivity) == "skiavk") 1 else 0)
            backgroundTintList = ColorStateList.valueOf(UiKit.PURPLE)
        }
        cRender.addView(spinnerRenderer)
        tvGpuInfo = TextView(this).apply {
            textSize = 12f; setTextColor(UiKit.TEXT_MUTED); setPadding(0, dp(8), 0, dp(8))
            text = "GPU: hubungkan Shizuku untuk mendeteksi"
        }
        cRender.addView(tvGpuInfo)

        val cClean = section("Pembersihan & Optimasi")
        cbClearCache = addCheck(cClean, "Bersihkan SEMUA Cache Aplikasi", Prefs.clearCache(this)) { Prefs.setClearCache(this, it) }
        addButton(cClean, "Kelola Whitelist Aplikasi (Jangan di-Kill)") { showAppPickerDialog() }

        val cFitur = section("Fitur Tambahan")
        cbDns = addCheck(cFitur, "Ping Booster (Cloudflare DNS)", Prefs.dns(this)) { Prefs.setDns(this, it) }
        cbAuto = addCheck(cFitur, "Auto-Boost saat game di daftar dibuka", Prefs.isAutoBoost(this)) { Prefs.setAutoBoost(this, it) }
        addButton(cFitur, "Buka Pengaturan Aksesibilitas") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

        val cEkstra = section("Fitur Ekstra (Eksperimental)")
        cbFreezeBloat = addCheck(cEkstra, "Bekukan Bloatware Sistem (Hemat RAM)", Prefs.freezeBloat(this)) { Prefs.setFreezeBloat(this, it) }

        var isThermalChecked = Prefs.thermalBypass(this)
        cbThermal = CheckBox(this).apply {
            text = "⚠️ [EKSTREM] Bypass Thermal (Matikan Pembatas Suhu)"
            isChecked = isThermalChecked
        }
        UiKit.styleCheckBox(cbThermal)
        cbThermal.setOnClickListener { view ->
            val cb = view as CheckBox
            if (cb.isChecked) {
                AlertDialog.Builder(this)
                    .setTitle("⚠️ PERINGATAN EKSTREM")
                    .setMessage("Fitur ini akan mematikan sistem perlindungan suhu Android dan pabrikan HP.\n\nHP Anda akan dipaksa bekerja 100% terus-menerus. Baterai bisa kembung, layar bisa rusak, dan komponen dalam bisa terbakar jika dipakai terlalu lama.\n\nGunakan hanya jika Anda benar-benar paham risikonya.")
                    .setPositiveButton("Saya Mengerti") { _, _ -> Prefs.setThermalBypass(this, true) }
                    .setNegativeButton("Batal") { _, _ -> cb.isChecked = false; Prefs.setThermalBypass(this, false) }
                    .setCancelable(false)
                    .show()
            } else {
                Prefs.setThermalBypass(this, false)
            }
        }
        cEkstra.addView(cbThermal)

        val cMulti = section("Mode Multitasking")
        cbStreaming = addCheck(cMulti, "Mode Stream (lindungi TikTok/YT)", Prefs.isStreamingMode(this)) { Prefs.setStreamingMode(this, it) }
        cbMusic = addCheck(cMulti, "Mode Musik Latar (lindungi Spotify)", Prefs.isMusicMode(this)) { Prefs.setMusicMode(this, it) }

        val cRun = section("Alat")
        addButton(cRun, "Terapkan Booster (tanpa membuka game)") { applyBooster(launchGame = false) }
        addButton(cRun, "Tampilkan Monitor Suhu") {
            if (!Settings.canDrawOverlays(this)) startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            else startForegroundServiceSafe(OverlayMonitor::class.java)
        }
        addButton(cRun, "Reset ke Normal") {
            stopService(Intent(this, PerformanceWatchdog::class.java))
            stopService(Intent(this, OverlayMonitor::class.java))
            lifecycleScope.launch(Dispatchers.IO) {
                val success = BoostEngine.restore(this@MainActivity)
                withContext(Dispatchers.Main) {
                    busy = false
                    if (success) {
                        toast("Sistem kembali normal.")
                    } else {
                        if (Prefs.isBoosted(this@MainActivity)) {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle("Reset Belum Tuntas")
                                .setMessage("Sebagian pengaturan booster mungkin masih aktif. Pastikan Shizuku berjalan.\n\nSilakan jalankan aplikasi Shizuku (aktifkan lewat Wireless Debugging), lalu tekan 'Reset ke Normal' sekali lagi untuk mengembalikan sistem.")
                                .setPositiveButton("Mengerti", null)
                                .show()
                        } else {
                            toast("Sistem sudah normal atau Shizuku mati.")
                        }
                    }
                }
            }
        }

        UiKit.entrance(layout)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F0620"))
                setStroke(dp(1), UiKit.CARD_STROKE)
            }
        }
        btnLaunch = UiKit.primaryButton(this, "", { onLaunchClicked() })
        bottomBar.addView(btnLaunch)
        root.addView(bottomBar)

        setContentView(root)

        rebuildGameBar()
        onGameChanged()

        Shizuku.addRequestPermissionResultListener(permListener)
        Shizuku.addBinderReceivedListenerSticky(binderListener)
        
        updateStatus()

        // PERBAIKAN: Deteksi sesi Boost yang menggantung (Crash / dibunuh sistem)
        if (Prefs.isBoosted(this)) {
            AlertDialog.Builder(this)
                .setTitle("Sesi Boost Aktif")
                .setMessage("Sistem mendeteksi sesi Boost dari sebelumnya mungkin masih aktif. Ingin mengembalikan HP ke kondisi normal?")
                .setPositiveButton("Reset Sekarang") { _, _ ->
                    lifecycleScope.launch(Dispatchers.IO) {
                        val success = BoostEngine.restore(this@MainActivity)
                        withContext(Dispatchers.Main) {
                            if (success) toast("Sistem kembali normal.")
                            else toast("Reset belum tuntas. Cek Shizuku lalu coba lagi.")
                        }
                    }
                }
                .setNegativeButton("Biarkan", null)
                .show()
        }
    }

    private fun initDefaultGames() {
        if (Prefs.getString(this, "games_init") != null) return
        val defaults = listOf(BoostEngine.GENSHIN, "com.mobile.legends", "com.dts.freefireth", "com.dts.freefiremax", "com.tencent.ig", "com.HoYoverse.hkrpgoversea", "com.activision.callofduty.shooter")
        val installed = defaults.filter { try { packageManager.getApplicationInfo(it, 0); true } catch (e: Exception) { false } }
        Prefs.saveGames(this, installed)
        Prefs.putString(this, "games_init", "1")
    }

    private fun appLabel(pkg: String): String = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
    private fun appIcon(pkg: String): Drawable? = try { packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null }
    private fun isGameApp(i: ApplicationInfo): Boolean { @Suppress("DEPRECATION") val flag = (i.flags and ApplicationInfo.FLAG_IS_GAME) != 0; return flag || i.category == ApplicationInfo.CATEGORY_GAME }

    private fun rebuildGameBar() {
        gameBar.removeAllViews()
        val selected = Prefs.selectedGame(this)
        for (pkg in Prefs.getGames(this)) {
            val chip = UiKit.gameChip(this, appIcon(pkg), appLabel(pkg), pkg == selected)
            chip.setOnClickListener {
                Prefs.setSelectedGame(this, pkg)
                rebuildGameBar()
                onGameChanged()
            }
            chip.setOnLongClickListener { confirmRemoveGame(pkg); true }
            gameBar.addView(chip)
        }
        val add = UiKit.gameChip(this, null, "Tambah", false, isAdd = true)
        add.setOnClickListener { showAddGameDialog() }
        gameBar.addView(add)
    }

    private fun onGameChanged() {
        val pkg = Prefs.selectedGame(this)
        btnLaunch.text = if (pkg.isEmpty()) "Pilih atau tambah game dulu" else "Boost & Buka ${appLabel(pkg)}"
        rendererGroup.visibility = if (pkg == BoostEngine.GENSHIN) View.VISIBLE else View.GONE
        
        if (pkg.isNotEmpty()) {
            val profileHz = Prefs.getGameProfileHz(this, pkg)
            if (profileHz > 0) {
                etHz.setText(profileHz.toInt().toString())
            } else {
                @Suppress("DEPRECATION")
                val screenHz = windowManager.defaultDisplay.refreshRate.toInt()
                etHz.setText(screenHz.toString())
            }
            
            val profileRenderer = Prefs.getGameProfileRenderer(this, pkg)
            if (profileRenderer.isNotEmpty()) {
                spinnerRenderer.setSelection(if (profileRenderer == "skiavk") 1 else 0)
            }
        }
    }

    private fun onLaunchClicked() { if (Prefs.selectedGame(this).isEmpty()) showAddGameDialog() else applyBooster(launchGame = true) }

    private fun confirmRemoveGame(pkg: String) {
        AlertDialog.Builder(this)
            .setTitle("Hapus dari daftar?")
            .setMessage("${appLabel(pkg)} akan dihapus dari daftar game.")
            .setPositiveButton("Hapus") { _, _ ->
                Prefs.saveGames(this, Prefs.getGames(this) - pkg)
                rebuildGameBar()
                onGameChanged()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showAddGameDialog() {
        toast("Memuat daftar aplikasi...")
        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val existing = Prefs.getGames(this@MainActivity).toSet()
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val apps = pm.queryIntentActivities(launcherIntent, 0)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != packageName && it.packageName !in existing }
                .sortedWith(compareByDescending<ApplicationInfo> { isGameApp(it) }.thenBy { pm.getApplicationLabel(it).toString().lowercase() })
            
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                if (apps.isEmpty()) { toast("Tidak ada aplikasi lain."); return@withContext }
                showCustomAppDialog("Tambah game ke daftar", apps, emptyArray()) { chosen ->
                    if (chosen.isNotEmpty()) {
                        val wasEmpty = Prefs.getGames(this@MainActivity).isEmpty()
                        Prefs.saveGames(this@MainActivity, Prefs.getGames(this@MainActivity) + chosen)
                        if (wasEmpty) Prefs.setSelectedGame(this@MainActivity, chosen.first())
                        rebuildGameBar()
                        onGameChanged()
                        toast("${chosen.size} game ditambahkan.")
                    }
                }
            }
        }
    }

    private fun showAppPickerDialog() {
        toast("Memuat daftar aplikasi...")
        lifecycleScope.launch(Dispatchers.IO) {
            val pm = packageManager
            val userApps = pm.getInstalledApplications(PackageManager.GET_META_DATA).filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 }.sortedBy { pm.getApplicationLabel(it).toString() }
            
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                showCustomAppDialog("Pilih Aplikasi yang Tidak Boleh di-Kill", userApps, selectedWhitelist.toTypedArray()) { chosen ->
                    selectedWhitelist.clear()
                    selectedWhitelist.addAll(chosen)
                    Prefs.saveWhitelist(this@MainActivity, selectedWhitelist)
                    toast("${selectedWhitelist.size} aplikasi dilindungi.")
                }
            }
        }
    }

    private fun showCustomAppDialog(title: String, apps: List<ApplicationInfo>, preChecked: Array<String>, onSave: (Set<String>) -> Unit) {
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_app_picker, null)
        val listView = dialogView.findViewById<ListView>(R.id.listApps)
        val tvTitle = dialogView.findViewById<TextView>(R.id.tvDialogTitle)
        val btnCancel = dialogView.findViewById<Button>(R.id.btnCancel)
        val btnSave = dialogView.findViewById<Button>(R.id.btnSave)
        
        tvTitle.text = title
        val chosen = preChecked.toMutableSet()

        val adapter = object : BaseAdapter() {
            override fun getCount() = apps.size
            override fun getItem(position: Int) = apps[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val view = convertView ?: LayoutInflater.from(this@MainActivity).inflate(R.layout.item_app_checkbox, parent, false)
                val app = apps[position]
                val icon = view.findViewById<ImageView>(R.id.imgAppIcon)
                val name = view.findViewById<TextView>(R.id.tvAppName)
                val cb = view.findViewById<CheckBox>(R.id.cbSelect)
                
                icon.setImageDrawable(appIcon(app.packageName))
                name.text = appLabel(app.packageName)
                cb.isChecked = chosen.contains(app.packageName)
                
                view.setOnClickListener {
                    if (chosen.contains(app.packageName)) chosen.remove(app.packageName) else chosen.add(app.packageName)
                    notifyDataSetChanged()
                }
                return view
            }
        }
        
        listView.adapter = adapter
        
        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()
            
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            onSave(chosen)
            dialog.dismiss()
        }
        
        dialog.show()
    }

    private fun addButton(parent: LinearLayout, text: String, primary: Boolean = false, onClick: () -> Unit): Button {
        val b = if (primary) UiKit.primaryButton(this, text, onClick) else UiKit.secondaryButton(this, text, onClick)
        parent.addView(b)
        return b
    }

    private fun addCheck(parent: LinearLayout, text: String, checked: Boolean, onChange: ((Boolean) -> Unit)? = null): CheckBox {
        val cb = CheckBox(this).apply { this.text = text; isChecked = checked }
        UiKit.styleCheckBox(cb)
        if (onChange != null) cb.setOnCheckedChangeListener { _, c -> onChange(c) }
        parent.addView(cb)
        return cb
    }

    private fun createInput(parent: LinearLayout, label: String, def: String): EditText {
        parent.addView(UiKit.mutedLabel(this, label))
        val et = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL; setText(def) }
        UiKit.styleEdit(et)
        parent.addView(et)
        return et
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    private fun startForegroundServiceSafe(cls: Class<*>) { try { ContextCompat.startForegroundService(this, Intent(this, cls)) } catch (e: Exception) { toast("Gagal: ${e.message}") } }

    private fun updateStatus() {
        if (!::tvStatus.isInitialized) return
        when {
            !ShizukuManager.isRunning() -> { tvStatus.text = "● Shizuku belum berjalan"; tvStatus.setTextColor(Color.parseColor("#FF6B8A")) }
            ShizukuManager.checkPermission() -> {
                tvStatus.text = "● Shizuku terhubung"; tvStatus.setTextColor(Color.parseColor("#7CFFB2"))
                refreshGpuInfo()
            }
            else -> { tvStatus.text = "● Shizuku berjalan, izin belum diberikan"; tvStatus.setTextColor(Color.parseColor("#FFD166")) }
        }
    }

    private fun refreshGpuInfo() {
        if (!::tvGpuInfo.isInitialized) return
        if (tvGpuInfo.text.startsWith("GPU Terdeteksi")) return
        lifecycleScope.launch(Dispatchers.IO) {
            val gpuName = ShizukuManager.getDeviceGpuName()
            withContext(Dispatchers.Main) { tvGpuInfo.text = "GPU Terdeteksi: $gpuName" }
        }
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        if(::btnLaunch.isInitialized) {
            pulse = ObjectAnimator.ofFloat(btnLaunch, View.ALPHA, 1f, 0.78f).apply {
                duration = 1100; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
            }
        }
    }

    override fun onPause() { pulse?.cancel(); if(::btnLaunch.isInitialized) btnLaunch.alpha = 1f; super.onPause() }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        Shizuku.removeBinderReceivedListener(binderListener)
        super.onDestroy()
    }

    private fun saveInputs() {
        val pkg = Prefs.selectedGame(this)
        val hz = (etHz.text.toString().replace(',', '.').toFloatOrNull() ?: 60f).coerceIn(30f, 144f)
        val renderer = if (spinnerRenderer.selectedItemPosition == 1) "skiavk" else ""
        
        if (pkg.isNotEmpty()) {
            Prefs.saveGameProfile(this, pkg, hz, renderer)
        }

        Prefs.saveSettings(
            this, hz, 
            cbClearCache.isChecked, 
            cbDns.isChecked, 
            cbAuto.isChecked, 
            renderer
        )
    }

    private fun applyBooster(launchGame: Boolean) {
        val pkg = Prefs.selectedGame(this)
        if (pkg.isEmpty()) { showAddGameDialog(); return }
        if (!ShizukuManager.checkPermission()) { toast("Hubungkan Shizuku dulu!"); return }
        if (busy) { toast("Masih memproses, tunggu sebentar..."); return }
        busy = true
        saveInputs()
        toast("Memproses booster...")

        lifecycleScope.launch(Dispatchers.IO) {
            val msg = try { BoostEngine.boost(this@MainActivity, pkg) } catch (e: Throwable) { "Gagal: ${e.message}" }
            withContext(Dispatchers.Main) {
                busy = false
                if (isFinishing || isDestroyed) return@withContext
                startForegroundServiceSafe(PerformanceWatchdog::class.java)
                
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("✅ Booster Aktif")
                    .setMessage(msg)
                    .setPositiveButton("Siap Main") { _, _ ->
                        if (launchGame) {
                            val i = packageManager.getLaunchIntentForPackage(pkg)
                            if (i != null) startActivity(i) else toast("Game belum terpasang.")
                        }
                    }
                    .setCancelable(false)
                    .show()
            }
        }
    }
}