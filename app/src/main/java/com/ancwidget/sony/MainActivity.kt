package com.ancwidget.sony

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var deviceName: TextView
    private lateinit var deviceRowSub: TextView
    private lateinit var statusText: TextView
    private lateinit var statusDot: View
    private lateinit var batL: TextView
    private lateinit var batR: TextView
    private lateinit var batC: TextView
    private lateinit var segments: List<Triple<AncMode, LinearLayout, Pair<ImageView, TextView>>>
    private lateinit var ambientCard: View
    private lateinit var ambientValue: TextView
    private lateinit var ambientSeek: SeekBar
    private lateinit var focusSwitch: Switch
    private lateinit var autoSwitch: Switch
    private lateinit var errorText: TextView
    private lateinit var logText: TextView
    private lateinit var logBody: View

    private var binding = false
    private val token = Any()
    private val listener: (HeadphoneState) -> Unit = { render(it) }
    private var pendingRelease: Updater.Release? = null
    private var ambientExpanded = false
    private var onMenuPage = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        AncController.init(this)

        deviceName = findViewById(R.id.device_name)
        deviceRowSub = findViewById(R.id.row_device_sub)
        statusText = findViewById(R.id.status_text)
        statusDot = findViewById(R.id.status_dot)
        batL = findViewById(R.id.bat_l_value)
        batR = findViewById(R.id.bat_r_value)
        batC = findViewById(R.id.bat_c_value)
        segments = listOf(
            seg(AncMode.NOISE_CANCELLING, R.id.mode_nc, R.id.mode_nc_icon, R.id.mode_nc_label),
            seg(AncMode.AMBIENT, R.id.mode_ambient, R.id.mode_ambient_icon, R.id.mode_ambient_label),
            seg(AncMode.OFF, R.id.mode_off, R.id.mode_off_icon, R.id.mode_off_label),
        )
        ambientCard = findViewById(R.id.ambient_card)
        ambientValue = findViewById(R.id.ambient_value)
        ambientSeek = findViewById(R.id.ambient_seek)
        focusSwitch = findViewById(R.id.focus_switch)
        autoSwitch = findViewById(R.id.auto_switch)
        errorText = findViewById(R.id.error_text)
        logText = findViewById(R.id.log_text)
        logBody = findViewById(R.id.log_body)

        for ((mode, view, _) in segments) {
            view.setOnClickListener { AncController.execute(this, AncController.Action.SetMode(mode)) }
        }

        ambientSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                ambientValue.text = (p + 1).toString()
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {
                AncController.execute(this@MainActivity, AncController.Action.SetAmbient(sb.progress + 1, null, null))
            }
        })
        focusSwitch.setOnCheckedChangeListener { _, checked ->
            if (!binding) AncController.execute(this, AncController.Action.SetAmbient(null, checked, null))
        }
        autoSwitch.setOnCheckedChangeListener { _, checked ->
            if (!binding) AncController.execute(this, AncController.Action.SetAmbient(null, null, checked))
        }

        val refresh = View.OnClickListener { AncController.execute(this, AncController.Action.Refresh) }
        findViewById<View>(R.id.btn_refresh).setOnClickListener(refresh)
        findViewById<View>(R.id.hero).setOnClickListener(refresh)
        findViewById<View>(R.id.row_device).setOnClickListener { chooseDevice() }
        findViewById<View>(R.id.row_all_settings).setOnClickListener { showPage(true) }
        findViewById<View>(R.id.nav_device).setOnClickListener { showPage(false) }
        findViewById<View>(R.id.nav_menu).setOnClickListener { showPage(true) }
        findViewById<View>(R.id.anc_header).setOnClickListener {
            ambientExpanded = !ambientExpanded
            render(StateStore.get(this))
        }
        showPage(false)
        findViewById<View>(R.id.row_widget).setOnClickListener { pinWidget() }
        findViewById<View>(R.id.row_tile).setOnClickListener { addTile() }
        findViewById<View>(R.id.row_log).setOnClickListener {
            val show = logBody.visibility != View.VISIBLE
            logBody.visibility = if (show) View.VISIBLE else View.GONE
            logText.text = Log.dump()
            if (show) logBody.post {
                findViewById<ScrollView>(R.id.page_menu).smoothScrollTo(0, logBody.top)
            }
        }
        findViewById<View>(R.id.btn_copy_log).setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("log", Log.dump()))
            Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
        }

        setupUpdater()
        requestNeededPermissions()
    }

    private fun showPage(menu: Boolean) {
        onMenuPage = menu
        findViewById<View>(R.id.page_device).visibility = if (menu) View.GONE else View.VISIBLE
        findViewById<View>(R.id.page_menu).visibility = if (menu) View.VISIBLE else View.GONE
        for ((id, on) in listOf(R.id.nav_device_icon to !menu, R.id.nav_menu_icon to menu)) {
            val icon = findViewById<ImageView>(id)
            icon.setBackgroundResource(if (on) R.drawable.nav_pill else R.drawable.nav_pill_off)
            icon.setColorFilter(getColor(if (on) R.color.on_accent else R.color.text_primary))
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (onMenuPage) {
            showPage(false)
            return
        }
        super.onBackPressed()
    }

    private fun seg(mode: AncMode, root: Int, icon: Int, label: Int) =
        Triple(mode, findViewById<LinearLayout>(root), findViewById<ImageView>(icon) to findViewById<TextView>(label))

    override fun onResume() {
        super.onResume()
        AncController.addListener(listener)
        render(StateStore.get(this))
        updateDeviceName()
        if (AncController.hasPermission(this)) {
            AncController.hold(token)
            AncController.execute(this, AncController.Action.Refresh)
        }
    }

    override fun onPause() {
        AncController.removeListener(listener)
        AncController.release(token)
        super.onPause()
    }

    // ---------------------------------------------------------------- permissions & device

    private fun requestNeededPermissions() {
        val perms = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) perms += Manifest.permission.BLUETOOTH_CONNECT
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) perms += Manifest.permission.POST_NOTIFICATIONS
        if (perms.isNotEmpty()) requestPermissions(perms.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (AncController.hasPermission(this)) {
            updateDeviceName()
            AncController.hold(token)
            AncController.execute(this, AncController.Action.Refresh)
        } else {
            render(StateStore.get(this))
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateDeviceName() {
        if (!AncController.hasPermission(this)) {
            deviceName.setText(R.string.app_short)
            deviceRowSub.setText(R.string.subtitle_need_permission)
            return
        }
        val bm = getSystemService(BluetoothManager::class.java)
        val bonded = try { bm?.adapter?.bondedDevices } catch (_: SecurityException) { null }
        val saved = Settings.deviceAddress(this)
        val dev = bonded?.firstOrNull { it.address == saved }
            ?: bonded?.firstOrNull { (it.name ?: "").contains("1000XM6", true) }
            ?: bonded?.firstOrNull { (it.name ?: "").contains("1000XM", true) }
        deviceName.text = dev?.name ?: getString(R.string.app_short)
        deviceRowSub.text = dev?.name ?: getString(R.string.subtitle_no_device)
    }

    @SuppressLint("MissingPermission")
    private fun chooseDevice() {
        if (!AncController.hasPermission(this)) { requestNeededPermissions(); return }
        val bm = getSystemService(BluetoothManager::class.java)
        val list = try { bm?.adapter?.bondedDevices?.toList() } catch (_: SecurityException) { null } ?: emptyList()
        if (list.isEmpty()) {
            Toast.makeText(this, R.string.err_no_device, Toast.LENGTH_LONG).show(); return
        }
        val names = list.map { (it.name ?: it.address) }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.choose_device)
            .setItems(names) { _, which ->
                Settings.setDeviceAddress(this, list[which].address)
                updateDeviceName()
                AncController.execute(this, AncController.Action.Refresh)
            }
            .show()
    }

    // ---------------------------------------------------------------- shortcuts

    private fun pinWidget() {
        val mgr = getSystemService(AppWidgetManager::class.java)
        if (mgr != null && mgr.isRequestPinAppWidgetSupported) {
            mgr.requestPinAppWidget(ComponentName(this, AncWidgetProvider::class.java), null, null)
        } else {
            Toast.makeText(this, R.string.widget_manual, Toast.LENGTH_LONG).show()
        }
    }

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            val sbm = getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(
                ComponentName(this, AncTileService::class.java),
                getString(R.string.tile_label),
                Icon.createWithResource(this, R.drawable.ic_earbud_tile),
                mainExecutor
            ) { }
        } else {
            Toast.makeText(this, R.string.tile_manual, Toast.LENGTH_LONG).show()
        }
    }

    // ---------------------------------------------------------------- updates

    private fun setupUpdater() {
        val row = findViewById<View>(R.id.row_update)
        val sub = findViewById<TextView>(R.id.row_update_sub)
        val progress = findViewById<ProgressBar>(R.id.update_progress)
        val installed = getString(R.string.version_current, Updater.currentVersionName(this))
        sub.text = installed
        var busy = false

        row.setOnClickListener {
            if (busy) return@setOnClickListener
            val release = pendingRelease
            if (release == null) {
                busy = true
                sub.text = getString(R.string.update_checking)
                Updater.check { r, err ->
                    busy = false
                    sub.text = when {
                        err != null -> getString(R.string.update_error, err)
                        r != null && r.versionCode > Updater.currentVersionCode(this) -> {
                            pendingRelease = r
                            getString(R.string.update_available, r.name) + " · " + getString(R.string.update_install)
                        }
                        else -> getString(R.string.update_none) + " · " + installed
                    }
                }
            } else {
                if (!Updater.canInstall(this)) {
                    sub.text = getString(R.string.update_need_permission)
                    Updater.openInstallPermissionSettings(this)
                    return@setOnClickListener
                }
                busy = true
                progress.visibility = View.VISIBLE
                progress.progress = 0
                Updater.downloadAndInstall(this, release) { pct, err ->
                    when {
                        pct < 0 -> {
                            busy = false
                            progress.visibility = View.GONE
                            sub.text = getString(R.string.update_error, err ?: "")
                        }
                        pct >= 100 -> {
                            busy = false
                            progress.progress = 100
                            sub.text = getString(R.string.update_installing)
                        }
                        else -> {
                            progress.progress = pct
                            sub.text = getString(R.string.update_downloading, pct)
                        }
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- rendering

    private fun render(st: HeadphoneState) {
        binding = true
        val (txt, dot) = when (st.link) {
            LinkState.CONNECTED -> getString(R.string.status_connected) to R.drawable.dot_green
            LinkState.CONNECTING -> getString(R.string.status_connecting) to R.drawable.dot_amber
            LinkState.ERROR -> getString(R.string.status_error_short) to R.drawable.dot_red
            LinkState.DISCONNECTED -> getString(R.string.status_idle) to R.drawable.dot_grey
        }
        statusText.text = txt
        statusDot.setBackgroundResource(dot)

        fun bat(v: TextView, level: Int, charging: Boolean) {
            v.text = if (level < 0) "—" else getString(if (charging) R.string.pct_charging else R.string.pct, level)
        }
        bat(batL, st.batteryLeft, st.chargingLeft)
        bat(batR, st.batteryRight, st.chargingRight)
        bat(batC, st.batteryCase, st.chargingCase)

        val shown = st.pendingMode ?: st.mode
        for ((mode, view, iv) in segments) {
            val selected = mode == shown
            iv.first.setBackgroundResource(if (selected) R.drawable.circle_on else R.drawable.circle_off)
            iv.first.setColorFilter(getColor(if (selected) R.color.on_accent else R.color.text_primary))
            view.isSelected = selected
        }

        ambientCard.visibility = if (shown == AncMode.AMBIENT || ambientExpanded) View.VISIBLE else View.GONE
        val rtl = window.decorView.layoutDirection == View.LAYOUT_DIRECTION_RTL
        findViewById<View>(R.id.anc_chevron).rotation =
            if (ambientCard.visibility == View.VISIBLE) (if (rtl) -90f else 90f) else 0f
        val level = st.ambientLevel.coerceIn(1, 20)
        ambientSeek.progress = level - 1
        ambientValue.text = level.toString()
        focusSwitch.isChecked = st.focusOnVoice
        autoSwitch.isChecked = st.autoAmbient
        autoSwitch.visibility = if (st.supportsAutoAmbient) View.VISIBLE else View.GONE
        ambientSeek.isEnabled = !st.autoAmbient
        ambientSeek.alpha = if (st.autoAmbient) 0.4f else 1f

        val err = st.lastError
        if (st.link == LinkState.ERROR && err != null) {
            errorText.visibility = View.VISIBLE
            errorText.text = err
        } else errorText.visibility = View.GONE

        if (logBody.visibility == View.VISIBLE) logText.text = Log.dump()
        binding = false
    }
}
