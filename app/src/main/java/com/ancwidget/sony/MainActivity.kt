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
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var subtitle: TextView
    private lateinit var statusText: TextView
    private lateinit var statusDot: View
    private lateinit var batL: TextView
    private lateinit var batR: TextView
    private lateinit var batC: TextView
    private lateinit var barL: ProgressBar
    private lateinit var barR: ProgressBar
    private lateinit var barC: ProgressBar
    private lateinit var modeNc: LinearLayout
    private lateinit var modeAmb: LinearLayout
    private lateinit var modeOff: LinearLayout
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        AncController.init(this)

        subtitle = findViewById(R.id.subtitle)
        statusText = findViewById(R.id.status_text)
        statusDot = findViewById(R.id.status_dot)
        batL = findViewById(R.id.bat_l_value)
        batR = findViewById(R.id.bat_r_value)
        batC = findViewById(R.id.bat_c_value)
        barL = findViewById(R.id.bat_l_bar)
        barR = findViewById(R.id.bat_r_bar)
        barC = findViewById(R.id.bat_c_bar)
        modeNc = findViewById(R.id.mode_nc)
        modeAmb = findViewById(R.id.mode_ambient)
        modeOff = findViewById(R.id.mode_off)
        ambientCard = findViewById(R.id.ambient_card)
        ambientValue = findViewById(R.id.ambient_value)
        ambientSeek = findViewById(R.id.ambient_seek)
        focusSwitch = findViewById(R.id.focus_switch)
        autoSwitch = findViewById(R.id.auto_switch)
        errorText = findViewById(R.id.error_text)
        logText = findViewById(R.id.log_text)
        logBody = findViewById(R.id.log_body)

        modeNc.setOnClickListener { AncController.execute(this, AncController.Action.SetMode(AncMode.NOISE_CANCELLING)) }
        modeAmb.setOnClickListener { AncController.execute(this, AncController.Action.SetMode(AncMode.AMBIENT)) }
        modeOff.setOnClickListener { AncController.execute(this, AncController.Action.SetMode(AncMode.OFF)) }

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

        findViewById<View>(R.id.btn_device).setOnClickListener { chooseDevice() }
        findViewById<View>(R.id.hero).setOnClickListener { AncController.execute(this, AncController.Action.Refresh) }
        findViewById<View>(R.id.btn_add_widget).setOnClickListener { pinWidget() }
        findViewById<View>(R.id.btn_add_tile).setOnClickListener { addTile() }
        findViewById<View>(R.id.log_header).setOnClickListener {
            logBody.visibility = if (logBody.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            logText.text = Log.dump()
        }
        findViewById<View>(R.id.btn_copy_log).setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("log", Log.dump()))
            Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
        }

        setupUpdater()
        requestNeededPermissions()
    }

    private var pendingRelease: Updater.Release? = null

    private fun setupUpdater() {
        val versionText = findViewById<TextView>(R.id.version_text)
        val status = findViewById<TextView>(R.id.update_status)
        val button = findViewById<TextView>(R.id.btn_update)
        val progress = findViewById<ProgressBar>(R.id.update_progress)
        versionText.text = getString(R.string.version_current, Updater.currentVersionName(this))

        fun showStatus(text: String) { status.visibility = View.VISIBLE; status.text = text }

        button.setOnClickListener {
            val release = pendingRelease
            if (release == null) {
                button.isEnabled = false
                showStatus(getString(R.string.update_checking))
                Updater.check { r, err ->
                    button.isEnabled = true
                    when {
                        err != null -> showStatus(getString(R.string.update_error, err))
                        r != null && r.versionCode > Updater.currentVersionCode(this) -> {
                            pendingRelease = r
                            showStatus(getString(R.string.update_available, r.name))
                            button.setText(R.string.update_install)
                        }
                        else -> showStatus(getString(R.string.update_none))
                    }
                }
            } else {
                if (!Updater.canInstall(this)) {
                    showStatus(getString(R.string.update_need_permission))
                    Updater.openInstallPermissionSettings(this)
                    return@setOnClickListener
                }
                button.isEnabled = false
                progress.visibility = View.VISIBLE
                progress.progress = 0
                Updater.downloadAndInstall(this, release) { pct, err ->
                    when {
                        pct < 0 -> {
                            button.isEnabled = true
                            progress.visibility = View.GONE
                            showStatus(getString(R.string.update_error, err ?: ""))
                        }
                        pct >= 100 -> { progress.progress = 100; showStatus(getString(R.string.update_installing)) }
                        else -> { progress.progress = pct; showStatus(getString(R.string.update_downloading, pct)) }
                    }
                }
            }
        }
    }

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
        if (!AncController.hasPermission(this)) { subtitle.setText(R.string.subtitle_need_permission); return }
        val bm = getSystemService(BluetoothManager::class.java)
        val bonded = try { bm?.adapter?.bondedDevices } catch (_: SecurityException) { null }
        val saved = Settings.deviceAddress(this)
        val dev = bonded?.firstOrNull { it.address == saved }
            ?: bonded?.firstOrNull { (it.name ?: "").contains("1000XM6", true) }
            ?: bonded?.firstOrNull { (it.name ?: "").contains("1000XM", true) }
        subtitle.text = dev?.name ?: getString(R.string.subtitle_no_device)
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

    private fun pinWidget() {
        val mgr = getSystemService(AppWidgetManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && mgr != null && mgr.isRequestPinAppWidgetSupported) {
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

    private fun render(st: HeadphoneState) {
        binding = true
        // Connection chip
        val (txt, dot) = when (st.link) {
            LinkState.CONNECTED -> getString(R.string.status_connected) to R.drawable.dot_green
            LinkState.CONNECTING -> getString(R.string.status_connecting) to R.drawable.dot_amber
            LinkState.ERROR -> getString(R.string.status_error_short) to R.drawable.dot_red
            LinkState.DISCONNECTED -> getString(R.string.status_idle) to R.drawable.dot_grey
        }
        statusText.text = txt
        statusDot.setBackgroundResource(dot)

        fun bat(v: TextView, bar: ProgressBar, level: Int, charging: Boolean) {
            if (level < 0) { v.text = "—"; bar.progress = 0 }
            else { v.text = getString(if (charging) R.string.pct_charging else R.string.pct, level); bar.progress = level }
        }
        bat(batL, barL, st.batteryLeft, st.chargingLeft)
        bat(batR, barR, st.batteryRight, st.chargingRight)
        bat(batC, barC, st.batteryCase, st.chargingCase)

        val shown = st.pendingMode ?: st.mode
        styleMode(modeNc, R.id.mode_nc_icon, shown == AncMode.NOISE_CANCELLING, R.drawable.mode_card_on_nc)
        styleMode(modeAmb, R.id.mode_ambient_icon, shown == AncMode.AMBIENT, R.drawable.mode_card_on_ambient)
        styleMode(modeOff, R.id.mode_off_icon, shown == AncMode.OFF, R.drawable.mode_card_on_off)

        ambientCard.visibility = if (shown == AncMode.AMBIENT) View.VISIBLE else View.GONE
        ambientSeek.progress = (st.ambientLevel.coerceIn(1, 20)) - 1
        ambientValue.text = st.ambientLevel.coerceIn(1, 20).toString()
        focusSwitch.isChecked = st.focusOnVoice
        autoSwitch.isChecked = st.autoAmbient
        autoSwitch.visibility = if (st.supportsAutoAmbient) View.VISIBLE else View.GONE
        ambientSeek.isEnabled = !st.autoAmbient

        if (st.link == LinkState.ERROR && st.lastError != null) {
            errorText.visibility = View.VISIBLE
            errorText.text = st.lastError
        } else errorText.visibility = View.GONE

        if (logBody.visibility == View.VISIBLE) logText.text = Log.dump()
        binding = false
    }

    private fun styleMode(card: LinearLayout, iconId: Int, selected: Boolean, onBg: Int) {
        card.setBackgroundResource(if (selected) onBg else R.drawable.mode_card_idle)
        val icon = card.findViewById<ImageView>(iconId)
        val fg = getColor(if (selected) R.color.on_accent else R.color.text_primary)
        icon.setColorFilter(fg)
        for (i in 0 until card.childCount) {
            val c = card.getChildAt(i)
            if (c is TextView) c.setTextColor(if (selected) fg else getColor(if (c.tag == "sub") R.color.text_secondary else R.color.text_primary))
        }
        card.findViewById<View>(iconId).isSelected = selected
    }
}
