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
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity(), Host {

    private enum class Page { DEVICE, EQ, MENU }

    private lateinit var deviceName: TextView
    private lateinit var deviceRowSub: TextView
    private lateinit var statusText: TextView
    private lateinit var statusDot: View
    private lateinit var batL: TextView
    private lateinit var batR: TextView
    private lateinit var batC: TextView
    private lateinit var ancButtons: List<Pair<AncMode, ImageView>>
    private lateinit var ambientCard: View
    private lateinit var ambientValue: TextView
    private lateinit var ambientSeek: SeekBar
    private lateinit var focusSwitch: Switch
    private lateinit var autoSwitch: Switch
    private lateinit var autoSensRow: View
    private lateinit var autoSensValue: TextView
    private lateinit var stcCard: View
    private lateinit var stcSwitch: Switch
    private lateinit var stcValue: TextView
    private lateinit var shortcutsBox: LinearLayout
    private lateinit var homeContent: View
    private lateinit var offlineView: View
    private lateinit var offlineProgress: View
    private lateinit var heroL: View
    private lateinit var heroR: View
    private lateinit var heroGlow: View

    /** Is the phone connected to the earbuds over Bluetooth? null = not known (yet). */
    private var btLinked: Boolean? = null
    private var btOn = true
    private var hasTarget = true
    private var connectingUntil = 0L
    private var wasOffline: Boolean? = null
    private var demoLinked: Boolean? = null
    private var lastLinkSeen: LinkState? = null
    private var btCheckSeq = 0
    private val floaters = ArrayList<android.animation.Animator>()
    private var intro: IntroAnimation? = null
    private var introSeek: Float? = null
    private lateinit var errorText: TextView
    private lateinit var logText: TextView
    private lateinit var logBody: View
    private lateinit var eqPillText: TextView
    private lateinit var listeningCard: View
    private lateinit var lmStandard: ImageView
    private lateinit var lmBgm: ImageView
    // equalizer page
    private lateinit var eqName: TextView
    private lateinit var eqDesc: TextView
    private lateinit var eqChart: EqChartView
    private lateinit var eqDots: LinearLayout
    private lateinit var eqEdit: TextView
    private lateinit var eqMini: EqChartView
    private lateinit var modeLabels: Map<AncMode, TextView>

    private var binding = false
    private val token = Any()
    private val listener: (HeadphoneState) -> Unit = { render(it) }
    private var pendingRelease: Updater.Release? = null
    private var ambientExpanded = false
    private var page = Page.DEVICE
    private var baseTab = Page.DEVICE

    // ---- settings screen stack (Host)
    private class Entry(val screen: Screen, val root: View, val ui: Ui)
    private val stack = ArrayList<Entry>()
    override val ctx get() = this
    override val expanded = mutableSetOf("sound")
    override fun state() = StateStore.get(this)
    override fun exec(action: AncController.Action) = AncController.execute(this, action)
    override fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    override fun refresh() = render(StateStore.get(this))

    override fun push(screen: Screen) {
        if (introSeek == null) intro?.finish()
        val (root, body) = Ui.page(this, screen.title) { pop() }
        val e = Entry(screen, root, Ui(this, body))
        stack.add(e)
        val host = findViewById<android.widget.FrameLayout>(R.id.page_stack)
        host.removeAllViews()
        host.addView(root)
        slideIn(root, forward = true)
        screen.onShow?.invoke(this)   // reset screen state before the first draw
        renderStack()
        updateVisibility()
    }

    override fun pop() {
        if (stack.isEmpty()) return
        stack.last().screen.onHide?.invoke(this)
        stack.removeAt(stack.size - 1)
        val host = findViewById<android.widget.FrameLayout>(R.id.page_stack)
        host.removeAllViews()
        stack.lastOrNull()?.let { host.addView(it.root); slideIn(it.root, forward = false) }
        renderStack()
        updateVisibility()
    }

    /** Pages slide in from the reading direction: from the left when going forward in Hebrew. */
    private fun slideIn(v: View, forward: Boolean) {
        val rtl = window.decorView.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val dir = (if (forward) 1 else -1) * (if (rtl) -1 else 1)
        v.alpha = 0f
        v.translationX = dir * 40 * resources.displayMetrics.density
        v.animate().alpha(1f).translationX(0f).setDuration(230)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.8f)).start()
    }

    private fun renderStack() {
        val e = stack.lastOrNull() ?: return
        if (e.ui.interacting) return
        e.ui.body.removeAllViews()
        e.screen.build(e.ui, StateStore.get(this))
    }

    override fun openEqualizer() = openEqualizerPage()

    private var afterActivityPermission: (() -> Unit)? = null

    override fun requestActivityPermission(then: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) { then(); return }
        afterActivityPermission = then
        requestPermissions(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), 2)
    }

    override fun choose(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val b = AlertDialog.Builder(this, R.style.AppDialog).setTitle(title)
        if (selected >= 0) {
            b.setSingleChoiceItems(options.toTypedArray(), selected) { d, i -> d.dismiss(); onPick(i) }
                .setNegativeButton(R.string.cancel, null)
        } else {
            b.setItems(options.toTypedArray()) { _, i -> onPick(i) }
        }
        b.show()
    }

    override fun confirm(title: String, message: String, yes: String, onYes: () -> Unit) {
        AlertDialog.Builder(this, R.style.AppDialog)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
    private var eqIndex = 0
    private var eqEditing = false

    /** The whole app runs in Hebrew, right to left, whatever language the phone is set to. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        val he = java.util.Locale.forLanguageTag("he-IL")
        java.util.Locale.setDefault(he)   // text direction "locale" follows the default locale
        val cfg = android.content.res.Configuration()
        cfg.setLocale(he)
        applyOverrideConfiguration(cfg)
    }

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
        ambientCard = findViewById(R.id.ambient_card)
        ambientValue = findViewById(R.id.ambient_value)
        ambientSeek = findViewById(R.id.ambient_seek)
        focusSwitch = findViewById(R.id.focus_switch)
        autoSwitch = findViewById(R.id.auto_switch)
        autoSensRow = findViewById(R.id.auto_sens_row)
        autoSensValue = findViewById(R.id.auto_sens_value)
        stcCard = findViewById(R.id.stc_card)
        stcSwitch = findViewById(R.id.stc_switch)
        stcValue = findViewById(R.id.stc_value)
        shortcutsBox = findViewById(R.id.shortcuts_box)
        homeContent = findViewById(R.id.home_content)
        offlineView = findViewById(R.id.offline_view)
        offlineProgress = findViewById(R.id.offline_progress)
        heroL = findViewById(R.id.hero_l)
        heroR = findViewById(R.id.hero_r)
        heroGlow = findViewById(R.id.hero_glow)
        errorText = findViewById(R.id.error_text)
        logText = findViewById(R.id.log_text)
        logBody = findViewById(R.id.log_body)
        eqPillText = findViewById(R.id.eq_pill_text)
        listeningCard = findViewById(R.id.listening_card)
        lmStandard = findViewById(R.id.lm_standard_icon)
        lmBgm = findViewById(R.id.lm_bgm_icon)
        eqName = findViewById(R.id.eq_name)
        eqDesc = findViewById(R.id.eq_desc)
        eqChart = findViewById(R.id.eq_chart)
        eqDots = findViewById(R.id.eq_dots)
        eqEdit = findViewById(R.id.eq_edit)
        eqMini = findViewById(R.id.eq_mini)
        eqMini.compact = true
        modeLabels = mapOf(
            AncMode.NOISE_CANCELLING to findViewById(R.id.mode_nc_label),
            AncMode.AMBIENT to findViewById(R.id.mode_ambient_label),
            AncMode.OFF to findViewById(R.id.mode_off_label),
        )

        // --- Ambient sound control
        ancButtons = listOf(
            AncMode.NOISE_CANCELLING to findViewById(R.id.mode_nc_icon),
            AncMode.AMBIENT to findViewById(R.id.mode_ambient_icon),
            AncMode.OFF to findViewById(R.id.mode_off_icon),
        )
        mapOf(R.id.mode_nc to AncMode.NOISE_CANCELLING, R.id.mode_ambient to AncMode.AMBIENT, R.id.mode_off to AncMode.OFF)
            .forEach { (id, mode) ->
                findViewById<View>(id).setOnClickListener { AncController.execute(this, AncController.Action.SetMode(mode)) }
            }
        findViewById<View>(R.id.anc_header).setOnClickListener {
            ambientExpanded = !ambientExpanded
            render(StateStore.get(this))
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
        autoSensRow.setOnClickListener {
            choose(getString(R.string.auto_ambient_sens), Screens.sensNames, StateStore.get(this).autoAmbientSensitivity) { i ->
                AncController.execute(this, AncController.Action.SetAmbient(null, null, null, i))
            }
        }

        // --- Speak-to-Chat card
        stcCard.setOnClickListener { push(Screens.speakToChat()) }
        stcSwitch.setOnCheckedChangeListener { _, checked ->
            if (!binding) AncController.execute(this, AncController.Action.SetSetting(S.STC, S.onOff(checked)))
        }
        findViewById<View>(R.id.edit_home).setOnClickListener { push(Screens.editHome()) }

        // --- Equalizer card + listening mode
        val openEq = View.OnClickListener { openEqualizerPage() }
        listOf(R.id.eq_card, R.id.eq_header, R.id.eq_pill).forEach { findViewById<View>(it).setOnClickListener(openEq) }
        findViewById<View>(R.id.lm_standard).setOnClickListener { AncController.execute(this, AncController.Action.SetBgm(false)) }
        findViewById<View>(R.id.lm_bgm).setOnClickListener { AncController.execute(this, AncController.Action.SetBgm(true)) }

        // --- Header buttons
        findViewById<View>(R.id.btn_power).setOnClickListener { confirmPowerOff() }

        // --- "not connected" screen
        findViewById<View>(R.id.btn_connect).setOnClickListener {
            if (!btOn || !hasTarget) { openBluetoothSettings(); return@setOnClickListener }
            connectingUntil = System.currentTimeMillis() + 15_000
            render(StateStore.get(this))
            if (!AncController.demo) {
                AncController.hold(token)
                AncController.execute(this, AncController.Action.Refresh)
            }
        }
        findViewById<View>(R.id.btn_switch).setOnClickListener { chooseDevice() }
        findViewById<View>(R.id.btn_bt_settings).setOnClickListener { openBluetoothSettings() }
        findViewById<View>(R.id.btn_more).setOnClickListener { showMoreMenu(it) }
        findViewById<View>(R.id.btn_info).setOnClickListener { AncController.execute(this, AncController.Action.Refresh) }
        findViewById<View>(R.id.hero).setOnClickListener { AncController.execute(this, AncController.Action.Refresh) }

        // --- Equalizer page
        buildDots()
        findViewById<View>(R.id.eq_back).setOnClickListener { showPage(baseTab) }
        findViewById<View>(R.id.eq_prev).setOnClickListener { stepPreset(-1) }
        findViewById<View>(R.id.eq_next).setOnClickListener { stepPreset(1) }
        eqChart.onSwipe = { stepPreset(it) }
        eqChart.onBandsChanged = { bands, final ->
            if (final) {
                val code = EqPresets.all[eqIndex].code
                AncController.execute(this, AncController.Action.SetEqBands(code, bands))
            }
        }
        eqEdit.setOnClickListener { toggleEdit() }

        // --- Menu page
        findViewById<View>(R.id.row_device).setOnClickListener { chooseDevice() }
        findViewById<View>(R.id.row_all_settings).setOnClickListener { push(Screens.allSettings()) }
        findViewById<View>(R.id.listening_header).setOnClickListener { push(Screens.listening()) }
        findViewById<View>(R.id.adaptive_card).setOnClickListener { push(Screens.adaptive()) }
        findViewById<View>(R.id.row_widget).setOnClickListener { pinWidget() }
        findViewById<View>(R.id.row_about).setOnClickListener { push(Screens.about()) }
        findViewById<View>(R.id.row_tile).setOnClickListener { addTile() }
        findViewById<View>(R.id.row_log).setOnClickListener {
            val show = logBody.visibility != View.VISIBLE
            logBody.visibility = if (show) View.VISIBLE else View.GONE
            logText.text = Log.dump()
            if (show) logBody.post { findViewById<ScrollView>(R.id.page_menu).smoothScrollTo(0, logBody.top) }
        }
        findViewById<View>(R.id.btn_copy_log).setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("log", Log.dump()))
            Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
        }
        setupUpdater()

        // --- Bottom navigation
        findViewById<View>(R.id.nav_device).setOnClickListener { selectTab(Page.DEVICE) }
        findViewById<View>(R.id.nav_menu).setOnClickListener { selectTab(Page.MENU) }
        showPage(Page.DEVICE)

        if (intent.getBooleanExtra("demo", false)) Demo.install(this) else requestNeededPermissions()
        intent.getStringExtra("screen")?.let { openNamed(it) }
    }

    /** Opens a page by name; used together with demo mode for the automatic screenshots. */
    private fun openNamed(name: String) {
        if (name.startsWith("intro:")) { introSeek = name.removePrefix("intro:").toFloatOrNull(); return }
        if (intent.getBooleanExtra("expandAll", false)) expanded.addAll(Screens.sectionKeys)
        when (name) {
            "home" -> Unit
            "homeAmbient" -> ambientExpanded = true
            "dialog" -> window.decorView.postDelayed({
                choose(getString(R.string.auto_ambient_sens), Screens.sensNames, 0) {}
            }, 600)
            "popup" -> window.decorView.postDelayed({ showMoreMenu(findViewById(R.id.btn_more)) }, 600)
            "offline" -> {
                demoLinked = false
                StateStore.update(this) { it.copy(link = LinkState.DISCONNECTED) }
            }
            "connecting" -> {
                demoLinked = false
                connectingUntil = System.currentTimeMillis() + 60_000
                StateStore.update(this) { it.copy(link = LinkState.CONNECTING) }
            }
            "confirm" -> window.decorView.postDelayed({ confirmPowerOff() }, 600)
            "menu" -> selectTab(Page.MENU)
            "allOpen" -> { expanded.addAll(Screens.sectionKeys); push(Screens.allSettings()) }
            "eq" -> openEqualizerPage()
            "eqEdit" -> { openEqualizerPage(); toggleEdit() }
            "eqSpeech" -> { AncController.execute(this, AncController.Action.SetEqPreset(SPEECH)); openEqualizerPage() }
            "homeSpeech" -> AncController.execute(this, AncController.Action.SetEqPreset(SPEECH))
            else -> Screens.byName(name)?.let { push(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        AncController.addListener(listener)
        registerBluetoothWatch()
        render(StateStore.get(this))
        updateDeviceName()
        // Connect only when the phone is connected to the earbuds (or when that can't be told)
        checkBluetooth { linked ->
            if (linked != false && !AncController.demo && AncController.hasPermission(this)) {
                AncController.hold(token)
                AncController.execute(this, AncController.Action.Refresh)
            }
        }
        // Screens that stop something when hidden (e.g. gesture practice mode) restart it on return
        if (resumedOnce) stack.lastOrNull()?.screen?.let { if (it.onHide != null) it.onShow?.invoke(this) }
        resumedOnce = true
    }

    private var resumedOnce = false

    override fun onPause() {
        if (introSeek == null) intro?.finish()
        stopFloat()
        unregisterBluetoothWatch()
        stack.lastOrNull()?.screen?.onHide?.invoke(this)
        AncController.removeListener(listener)
        AncController.release(token)
        super.onPause()
    }

    // ---------------------------------------------------------------- navigation

    private fun showPage(p: Page) {
        page = p
        if (p != Page.EQ) baseTab = p
        if (p != Page.EQ && eqEditing) eqEditing = false
        updateVisibility()
    }

    private fun selectTab(p: Page) {
        if (introSeek == null) intro?.finish()
        stack.lastOrNull()?.screen?.onHide?.invoke(this)
        stack.clear()
        findViewById<android.widget.FrameLayout>(R.id.page_stack).removeAllViews()
        showPage(p)
    }

    private fun updateVisibility() {
        val p = page
        val showEq = p == Page.EQ
        val showStack = !showEq && stack.isNotEmpty()
        findViewById<View>(R.id.page_device).visibility = if (!showEq && !showStack && p == Page.DEVICE) View.VISIBLE else View.GONE
        findViewById<View>(R.id.page_menu).visibility = if (!showEq && !showStack && p == Page.MENU) View.VISIBLE else View.GONE
        findViewById<View>(R.id.page_eq).visibility = if (showEq) View.VISIBLE else View.GONE
        findViewById<View>(R.id.page_stack).visibility = if (showStack) View.VISIBLE else View.GONE
        val deviceTab = baseTab != Page.MENU
        for ((id, on) in listOf(R.id.nav_device_icon to deviceTab, R.id.nav_menu_icon to !deviceTab)) {
            val icon = findViewById<ImageView>(id)
            icon.setBackgroundResource(if (on) R.drawable.nav_pill else R.drawable.nav_pill_off)
            icon.setColorFilter(getColor(if (on) R.color.on_accent else R.color.text_primary))
        }
        // light status bar on the light equalizer page
        @Suppress("DEPRECATION")
        val flags = window.decorView.systemUiVisibility
        @Suppress("DEPRECATION")
        val light = showEq || showStack
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (light)
            flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        @Suppress("DEPRECATION")
        window.statusBarColor = getColor(if (light) R.color.page_light else R.color.bg)
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            page == Page.EQ -> showPage(baseTab)
            stack.isNotEmpty() -> pop()
            page != Page.DEVICE -> showPage(Page.DEVICE)
            else -> super.onBackPressed()
        }
    }

    // ---------------------------------------------------------------- equalizer

    private fun openEqualizerPage() {
        val st = StateStore.get(this)
        eqIndex = EqPresets.indexOf(EqPresets.current(st).code)
        showPage(Page.EQ)
        renderEq(st)
    }

    private fun buildDots() {
        eqDots.removeAllViews()
        val d = resources.displayMetrics.density
        for (i in EqPresets.all.indices) {
            val v = View(this)
            val lp = LinearLayout.LayoutParams((6 * d).toInt(), (6 * d).toInt())
            lp.marginStart = (5 * d).toInt()
            lp.marginEnd = (5 * d).toInt()
            v.layoutParams = lp
            eqDots.addView(v)
        }
    }

    private fun stepPreset(delta: Int) {
        if (eqEditing) return
        val n = EqPresets.all.size
        eqIndex = (eqIndex + delta + n) % n
        AncController.execute(this, AncController.Action.SetEqPreset(EqPresets.all[eqIndex].code))
        renderEq(StateStore.get(this))
    }

    private fun toggleEdit() {
        if (!eqEditing) {
            val preset = EqPresets.all[eqIndex]
            if (!preset.editable) {
                // Editing a fixed preset starts a manual setting based on it
                val base = eqChart.bands
                eqIndex = EqPresets.indexOf(EqPresets.MANUAL)
                AncController.execute(this, AncController.Action.SetEqBands(EqPresets.MANUAL, base))
            }
            eqEditing = true
        } else {
            eqEditing = false
        }
        renderEq(StateStore.get(this))
    }

    private fun renderEq(st: HeadphoneState) {
        val preset = EqPresets.all[eqIndex]
        eqName.setText(preset.name)
        eqDesc.text = if (preset.desc != 0) getString(preset.desc) else ""
        val bands = when {
            preset.code == SPEECH -> preset.defaults
            st.eqPreset == preset.code -> st.eqBands
            else -> st.customBands[preset.code] ?: preset.defaults
        }
        if (!eqChart.dragging) eqChart.bands = bands
        eqChart.dimmed = preset.code == 0x00
        eqChart.editable = eqEditing
        eqEdit.setText(if (eqEditing) R.string.eq_done else R.string.eq_edit)
        findViewById<View>(R.id.eq_prev).alpha = if (eqEditing) 0.3f else 1f
        findViewById<View>(R.id.eq_next).alpha = if (eqEditing) 0.3f else 1f
        for (i in 0 until eqDots.childCount) {
            eqDots.getChildAt(i).setBackgroundResource(if (i == eqIndex) R.drawable.dot_page_on else R.drawable.dot_page_off)
        }
        findViewById<View>(R.id.eq_unsupported).visibility = if (st.eqSupported) View.GONE else View.VISIBLE
    }

    // ---------------------------------------------------------------- header actions

    private fun confirmPowerOff() {
        AlertDialog.Builder(this, R.style.AppDialog)
            .setTitle(R.string.power_off_title)
            .setMessage(R.string.power_off_msg)
            .setPositiveButton(R.string.power_off_yes) { _, _ ->
                AncController.execute(this, AncController.Action.PowerOff)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showMoreMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 4, 0, R.string.all_device_settings)
        pm.menu.add(0, 1, 1, R.string.refresh)
        pm.menu.add(0, 2, 1, R.string.choose_device)
        pm.menu.add(0, 5, 1, R.string.edit_home)
        pm.menu.add(0, 3, 2, R.string.check_update)
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                4 -> push(Screens.allSettings())
                5 -> push(Screens.editHome())
                1 -> AncController.execute(this, AncController.Action.Refresh)
                2 -> chooseDevice()
                3 -> {
                    selectTab(Page.MENU)
                    findViewById<View>(R.id.row_update).performClick()
                }
            }
            true
        }
        pm.show()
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
        if (requestCode == 2) {
            val cb = afterActivityPermission
            afterActivityPermission = null
            if (Adaptive.hasPermission(this)) cb?.invoke()
            else toast("בלי הרשאת \"פעילות גופנית\" אי אפשר לזהות הליכה או נסיעה")
            renderStack()
            return
        }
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
        AlertDialog.Builder(this, R.style.AppDialog)
            .setTitle(R.string.choose_device)
            .setItems(names) { _, which ->
                val changed = Settings.deviceAddress(this) != list[which].address
                Settings.setDeviceAddress(this, list[which].address)
                updateDeviceName()
                if (changed) AncController.dropConnection()
                checkBluetooth()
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

    private fun codecName(c: Int): String? = when (c) {
        0x01 -> "SBC"
        0x02 -> "AAC"
        0x10 -> "LDAC"
        0x20 -> "aptX"
        0x21 -> "aptX HD"
        0x30 -> "LC3"
        else -> null
    }

    private fun dseeName(t: Int): String? = when (t) {
        0x00 -> "DSEE HX"
        0x01 -> "DSEE"
        0x02 -> "DSEE Extreme"
        0x03 -> "DSEE Ultimate"
        else -> null
    }

    private fun render(st: HeadphoneState) {
        binding = true

        // Codec / connection line under the battery
        val codecLine = listOfNotNull(codecName(st.codec), if (st.dseeShown) dseeName(st.dseeType) else null)
            .joinToString("  ·  ")
        val (dot, text) = when (st.link) {
            LinkState.CONNECTED -> R.drawable.dot_green to codecLine.ifEmpty { getString(R.string.status_connected) }
            LinkState.CONNECTING -> R.drawable.dot_amber to getString(R.string.status_connecting)
            LinkState.ERROR -> R.drawable.dot_red to getString(R.string.status_error_short)
            LinkState.DISCONNECTED -> R.drawable.dot_grey to codecLine.ifEmpty { getString(R.string.status_idle) }
        }
        statusText.text = text
        statusDot.setBackgroundResource(dot)
        statusDot.visibility = if (text == codecLine && codecLine.isNotEmpty()) View.GONE else View.VISIBLE

        fun bat(v: TextView, level: Int, charging: Boolean) {
            v.text = if (level < 0) "—" else getString(if (charging) R.string.pct_charging else R.string.pct, level)
        }
        bat(batL, st.batteryLeft, st.chargingLeft)
        bat(batR, st.batteryRight, st.chargingRight)
        bat(batC, st.batteryCase, st.chargingCase)

        // Ambient sound control
        val shown = st.pendingMode ?: st.mode
        for ((mode, icon) in ancButtons) circle(icon, mode == shown)
        for ((mode, label) in modeLabels) {
            val on = mode == shown
            label.setTextColor(getColor(if (on) R.color.accent else R.color.text_primary))
            label.typeface = resources.getFont(if (on) R.font.heebo_bold else R.font.heebo_regular)
        }
        ambientCard.visibility = if (shown == AncMode.AMBIENT || ambientExpanded) View.VISIBLE else View.GONE
        val rtl = window.decorView.layoutDirection == View.LAYOUT_DIRECTION_RTL
        findViewById<View>(R.id.anc_header_chevron).rotation =
            if (ambientCard.visibility == View.VISIBLE) (if (rtl) -90f else 90f) else 0f
        val level = st.ambientLevel.coerceIn(1, 20)
        ambientSeek.progress = level - 1
        ambientValue.text = level.toString()
        focusSwitch.isChecked = st.focusOnVoice
        autoSwitch.isChecked = st.autoAmbient
        autoSwitch.visibility = if (st.supportsAutoAmbient) View.VISIBLE else View.GONE
        ambientSeek.isEnabled = !st.autoAmbient
        ambientSeek.alpha = if (st.autoAmbient) 0.4f else 1f
        autoSensRow.visibility = if (st.supportsAutoAmbient && st.autoAmbient) View.VISIBLE else View.GONE
        autoSensValue.text = Screens.sensName(st.autoAmbientSensitivity)

        // Speak-to-Chat
        stcSwitch.isChecked = S.isOn(st.settings[S.STC])
        stcValue.text = Screens.stcSummary(st.settings).takeIf { S.STC in st.settings } ?: ""
        stcValue.visibility = if (stcValue.text.isNullOrEmpty()) View.GONE else View.VISIBLE

        // Equalizer card
        eqPillText.setText(EqPresets.current(st).name)
        eqMini.bands = EqPresets.currentBands(st)

        // Adaptive sound control
        findViewById<TextView>(R.id.adaptive_value).text = if (Adaptive.isEnabled(this))
            "פועל" + (Adaptive.current(this)?.let { " · ${it.title}" } ?: "") else "כבוי"

        // Listening mode
        circle(lmStandard, !st.bgmOn)
        circle(lmBgm, st.bgmOn)

        applyHomeLayout(st)
        renderConnection(st)

        val err = st.lastError
        if (st.link == LinkState.ERROR && err != null) {
            errorText.visibility = View.VISIBLE
            errorText.text = err
        } else errorText.visibility = View.GONE

        if (page == Page.EQ) renderEq(st)
        if (stack.isNotEmpty()) renderStack()
        if (logBody.visibility == View.VISIBLE) logText.text = Log.dump()
        binding = false
    }

    // ---------------------------------------------------------------- connection screen

    /** Shows the controls when the earbuds are connected, otherwise a screen that helps connecting them. */
    private fun renderConnection(st: HeadphoneState) {
        val now = System.currentTimeMillis()
        if (st.link == LinkState.CONNECTED) connectingUntil = 0
        if (st.link != lastLinkSeen) {
            lastLinkSeen = st.link
            if (st.link == LinkState.CONNECTED || st.link == LinkState.DISCONNECTED) window.decorView.post { checkBluetooth() }
        }
        if (st.link == LinkState.ERROR && connectingUntil > now) {
            connectingUntil = 0
            toast(getString(R.string.offline_failed))
        }
        val liveLink = AncController.isConnected || (AncController.demo && st.link == LinkState.CONNECTED)
        val offline = !btOn || !hasTarget || (btLinked == false && !liveLink)
        offlineView.visibility = if (offline) View.VISIBLE else View.GONE
        homeContent.visibility = if (offline) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btn_power).visibility = if (offline) View.INVISIBLE else View.VISIBLE
        if (offline) {
            val title = findViewById<TextView>(R.id.offline_title)
            val text = findViewById<TextView>(R.id.offline_text)
            when {
                !btOn -> { title.setText(R.string.offline_bt_off); text.setText(R.string.offline_bt_off_text) }
                !hasTarget -> { title.setText(R.string.offline_no_device); text.setText(R.string.offline_no_device_text) }
                else -> { title.setText(R.string.offline_title); text.setText(R.string.offline_text) }
            }
            findViewById<TextView>(R.id.offline_name).text = deviceName.text
            val connecting = st.link == LinkState.CONNECTING || connectingUntil > now
            offlineProgress.visibility = if (connecting && btOn && hasTarget) View.VISIBLE else View.GONE
            findViewById<View>(R.id.btn_connect).isEnabled = !connecting
            findViewById<View>(R.id.btn_connect).alpha = if (connecting) 0.5f else 1f
            stopFloat()
        } else if (wasOffline != false) {
            // First time the controls appear (app opened, or the earbuds just connected):
            // the case opens and the earbuds float out to their place
            startIntro()
        }
        wasOffline = offline
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun checkBluetooth(done: (Boolean?) -> Unit = {}) {
        fun finish(v: Boolean?) {
            btLinked = v
            render(StateStore.get(this))
            AncWidgetProvider.updateAll(this)   // the widget shows the same connected / not-connected state
            done(v)
        }
        if (AncController.demo) { btOn = true; hasTarget = true; finish(demoLinked ?: true); return }
        if (!AncController.hasPermission(this)) { finish(null); return }
        val adapter = getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
        if (adapter == null) { finish(null); return }
        btOn = adapter.isEnabled
        if (!btOn) { finish(false); return }
        val target = AncController.targetDevice()
        hasTarget = target != null
        if (target == null) { finish(false); return }
        // 1) Is there a Bluetooth link to the earbuds at all? (works on most phones)
        val acl: Boolean? = try {
            target.javaClass.getMethod("isConnected").invoke(target) as? Boolean
        } catch (_: Throwable) { null }
        if (acl != null) { finish(acl); return }
        // 2) Otherwise ask the audio profiles, but never wait more than 2 seconds for them
        val seq = ++btCheckSeq
        val profiles = mutableListOf(android.bluetooth.BluetoothProfile.A2DP, android.bluetooth.BluetoothProfile.HEADSET)
        if (android.os.Build.VERSION.SDK_INT >= 33) profiles += android.bluetooth.BluetoothProfile.LE_AUDIO
        var pending = profiles.size
        var found = false
        var finished = false
        val main = android.os.Handler(mainLooper)
        fun complete() { if (!finished && seq == btCheckSeq) { finished = true; finish(found) } }
        main.postDelayed({ complete() }, 2000)
        for (p in profiles) {
            val ok = try {
                adapter.getProfileProxy(this, object : android.bluetooth.BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: android.bluetooth.BluetoothProfile) {
                        try { if (proxy.connectedDevices.any { it.address == target.address }) found = true } catch (_: Exception) {}
                        try { adapter.closeProfileProxy(profile, proxy) } catch (_: Exception) {}
                        main.post { if (--pending == 0) complete() }
                    }
                    override fun onServiceDisconnected(profile: Int) {}
                }, p)
            } catch (_: Exception) { false }
            if (!ok) pending--
        }
        if (pending == 0) complete()
    }

    private val btWatch = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            window.decorView.postDelayed({ checkBluetooth() }, 600)
        }
    }
    private var btWatchOn = false

    private fun registerBluetoothWatch() {
        if (btWatchOn || AncController.demo) return
        val f = android.content.IntentFilter().apply {
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(btWatch, f, android.content.Context.RECEIVER_EXPORTED)
            else registerReceiver(btWatch, f)
            btWatchOn = true
        } catch (_: Exception) {}
    }

    private fun unregisterBluetoothWatch() {
        if (!btWatchOn) return
        try { unregisterReceiver(btWatch) } catch (_: Exception) {}
        btWatchOn = false
    }

    private fun openBluetoothSettings() {
        try { startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- earbuds animation

    private fun startIntro() {
        stopFloat()
        intro?.finish()
        val seek = introSeek
        val animOn = android.animation.ValueAnimator.areAnimatorsEnabled()
        if (page != Page.DEVICE || stack.isNotEmpty() || (seek == null && !animOn)) { if (animOn) startFloat(); return }
        if (seek == null && !IntroAnimation.enabled(this)) { playRise(); return }
        val box = homeContent as LinearLayout
        val content = (0 until box.childCount).map { box.getChildAt(it) }.filter { it.id != R.id.home_content_top }
        window.decorView.post {
            if (isFinishing) return@post
            val a = IntroAnimation(this, findViewById(R.id.pages_root), heroL, heroR, heroGlow, content,
                onHandOff = { startFloat() }, onDone = { intro = null })
            intro = a
            val ok = if (seek != null) a.showFrame(seek) else a.start()
            if (!ok) { intro = null; startFloat() }
        }
    }

    /** The two earbuds rise from below, turning upright, one slightly after the other; then they float gently. */
    private fun playRise() {
        stopFloat()
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        val d = resources.displayMetrics.density
        val buds = listOf(heroL, heroR)
        buds.forEachIndexed { i, v ->
            v.animate().cancel()
            v.cameraDistance = 9000 * d
            v.translationY = 90 * d
            v.alpha = 0f
            v.scaleX = 0.68f; v.scaleY = 0.68f
            v.rotationX = 42f
            v.rotation = if (i == 0) -18f else 16f
            v.animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f).rotationX(0f).rotation(0f)
                .setStartDelay(150L + i * 300L).setDuration(2200)
                .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.61f, 0.36f, 1f))
                .withEndAction { if (i == buds.lastIndex) startFloat() }
                .start()
        }
        heroGlow.alpha = 0f
        heroGlow.animate().alpha(1f).setStartDelay(600).setDuration(1600).start()
    }

    /** Slow, endless up-and-down drift with a slight tilt, each earbud on its own rhythm. */
    private fun startFloat() {
        stopFloat()
        if (!android.animation.ValueAnimator.areAnimatorsEnabled()) return
        val d = resources.displayMetrics.density
        listOf(heroL, heroR).forEachIndexed { i, v ->
            val a = android.animation.ObjectAnimator.ofPropertyValuesHolder(
                v,
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, (if (i == 0) -4f else -5f) * d),
                android.animation.PropertyValuesHolder.ofFloat(View.ROTATION, 0f, if (i == 0) -2f else 2.5f),
            )
            a.duration = if (i == 0) 2600 else 3100
            a.startDelay = if (i == 0) 0 else 700
            a.repeatCount = android.animation.ValueAnimator.INFINITE
            a.repeatMode = android.animation.ValueAnimator.REVERSE
            a.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            a.start()
            floaters += a
        }
    }

    private fun stopFloat() {
        floaters.forEach { it.cancel() }
        floaters.clear()
    }

    /** Orders and shows/hides the shortcut cards as chosen in "עריכת מסך הבית". */
    private fun applyHomeLayout(st: HeadphoneState) {
        val views = mapOf(
            HomeCards.ANC to findViewById<View>(R.id.anc_card),
            HomeCards.EQ to findViewById<View>(R.id.eq_card),
            HomeCards.LISTENING to listeningCard,
            HomeCards.STC to stcCard,
            HomeCards.ADAPTIVE to findViewById<View>(R.id.adaptive_card),
        )
        val order = HomeCards.order(this).mapNotNull { views[it] }
        val current = (0 until shortcutsBox.childCount).map { shortcutsBox.getChildAt(it) }
        if (current != order) {
            shortcutsBox.removeAllViews()
            order.forEach { shortcutsBox.addView(it) }
        }
        val hidden = HomeCards.hidden(this)
        var any = false
        for ((key, v) in views) {
            val supported = when (key) {
                HomeCards.EQ -> st.eqSupported
                HomeCards.LISTENING -> st.bgmSupported
                HomeCards.STC -> st.stcSupported || S.STC in st.settings
                else -> true
            }
            val show = supported && key !in hidden
            v.visibility = if (show) View.VISIBLE else View.GONE
            any = any || show
        }
        findViewById<View>(R.id.shortcuts_label).visibility = if (any) View.VISIBLE else View.GONE
    }

    private fun circle(icon: ImageView, selected: Boolean) {
        val was = icon.tag as? Boolean
        icon.tag = selected
        icon.setBackgroundResource(if (selected) R.drawable.circle_on else R.drawable.circle_off)
        icon.setColorFilter(getColor(if (selected) R.color.on_accent else R.color.text_primary))
        if (selected && was == false) {
            // small "pop" when a mode becomes active
            icon.scaleX = 0.82f; icon.scaleY = 0.82f
            icon.animate().scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
        }
    }
}
