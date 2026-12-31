package com.ancwidget.sony

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/**
 * Talks to the headphones. Connects on demand, performs commands and keeps the link
 * open for a few seconds afterwards (so repeated taps are instant), then lets go so that
 * Sony's own app is not blocked.
 */
object AncController {
    sealed class Action {
        object Refresh : Action()
        object Cycle : Action()
        data class SetMode(val mode: AncMode) : Action()
        data class SetAmbient(val level: Int?, val focusOnVoice: Boolean?, val autoAmbient: Boolean?, val sensitivity: Int? = null) : Action()
        data class SetEqPreset(val code: Int) : Action()
        data class SetEqBands(val code: Int, val bands: List<Int>) : Action()
        data class SetBgm(val on: Boolean) : Action()
        object PowerOff : Action()
        object LoadSettings : Action()
        data class SetSetting(val key: String, val value: Int) : Action()
        data class SetBgmRoom(val room: Int) : Action()
        data class Apply(val mode: AncMode, val level: Int?) : Action()
        object LoadDevices : Action()
        data class DeviceOp(val mac: String, val op: Int) : Action()   // 0 disconnect, 1 connect, 2 unpair
        object PairingMode : Action()
        object FitTest : Action()
        object FitCancel : Action()
        data class GestureTraining(val start: Boolean) : Action()
        /** Gestures of a custom touch set: preset (e.g. 0x71) → gesture/function pairs. */
        data class SetTouchCustom(val preset: Int, val acts: List<Touch.Act>) : Action()
    }

    /** Preview mode: actions only change the shown state, nothing is sent. */
    @Volatile var demo = false

    private const val LINGER_MS = 6_000L
    private const val LINGER_HELD_MS = 60_000L

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "anc-worker").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(HeadphoneState) -> Unit>()
    private val idleListeners = CopyOnWriteArraySet<() -> Unit>()
    private val holders = CopyOnWriteArraySet<Any>()
    private val gestureListeners = CopyOnWriteArraySet<(Int) -> Unit>()

    /** Head-gesture events reported in practice mode: 0 = nod, 1 = shake. */
    fun addGestureListener(l: (Int) -> Unit) { gestureListeners.add(l) }
    fun removeGestureListener(l: (Int) -> Unit) { gestureListeners.remove(l) }

    @Volatile private var session: SonySession? = null
    private var asmType = SonyProtocol.ASM_DUAL_NC_MODE_SWITCH_NA
    private var batteryDualType = SonyProtocol.BATTERY_DUAL_THD
    private var batteryCaseType = SonyProtocol.BATTERY_CASE_THD
    private var hasCaseBattery = true
    private var bgmType = -1
    private var hasCodec = false
    private var hasUpscaling = false
    private lateinit var appCtx: Context
    private val disconnectRunnable = Runnable { worker.execute { disconnectNow() } }

    fun addListener(l: (HeadphoneState) -> Unit) { listeners.add(l) }
    fun removeListener(l: (HeadphoneState) -> Unit) { listeners.remove(l) }
    fun addIdleListener(l: () -> Unit) { idleListeners.add(l) }
    fun removeIdleListener(l: () -> Unit) { idleListeners.remove(l) }

    val isConnected: Boolean get() = session?.isOpen == true

    /** Keeps the connection alive while [token] is held (e.g. while the app screen is visible). */
    fun hold(token: Any) { holders.add(token); main.removeCallbacks(disconnectRunnable) }
    fun release(token: Any) { holders.remove(token); scheduleDisconnect() }

    fun hasPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun init(ctx: Context) {
        if (!::appCtx.isInitialized) appCtx = ctx.applicationContext
    }

    fun execute(ctx: Context, requested: Action) {
        init(ctx)
        main.removeCallbacks(disconnectRunnable)
        var action = requested
        if (action is Action.Cycle) {
            val st = currentState()
            action = Action.SetMode((st.pendingMode ?: st.mode).next())
        }
        if (action is Action.SetMode) {
            // Optimistic UI: show the new mode right away
            val target = action.mode
            publish { it.copy(pendingMode = target) }
        }
        when (val a = action) {
            is Action.SetEqPreset -> publish {
                if (a.code == SPEECH) it.copy(eqPreset = EqPresets.MANUAL, eqBands = SPEECH_BANDS)
                else it.copy(eqPreset = a.code, eqBands = it.customBands[a.code] ?: EqPresets.byCode(a.code)?.defaults ?: it.eqBands)
            }
            is Action.SetEqBands -> publish {
                it.copy(eqPreset = a.code, eqBands = a.bands, customBands = it.customBands + (a.code to a.bands))
            }
            is Action.SetBgm -> publish { it.copy(bgmOn = a.on) }
            is Action.SetBgmRoom -> publish { it.copy(bgmRoom = a.room) }
            is Action.Apply -> publish {
                it.copy(pendingMode = a.mode, ambientLevel = if (a.mode == AncMode.AMBIENT) a.level ?: it.ambientLevel else it.ambientLevel)
            }
            is Action.FitTest -> publish { it.copy(settings = it.settings + (S.FIT_STATE to 1) - S.FIT_L - S.FIT_R - S.FIT_ERR) }
            is Action.FitCancel -> { fitCancelled = true; publish { it.copy(settings = it.settings + (S.FIT_STATE to 0)) } }
            is Action.SetSetting -> publish { it.copy(settings = it.settings + (a.key to a.value)) }
            is Action.SetTouchCustom -> publish {
                val map = LinkedHashMap(Touch.custom(it))
                map[a.preset] = a.acts
                it.copy(touchExt = Touch.hex(Touch.encodeExt(it.touchType, map)))
            }
            else -> Unit
        }
        if (demo) {
            if (action is Action.SetMode) { val m = action.mode; publish { it.copy(mode = m, pendingMode = null) } }
            if (action is Action.SetAmbient) publish {
                it.copy(ambientLevel = action.level ?: it.ambientLevel, focusOnVoice = action.focusOnVoice ?: it.focusOnVoice,
                    autoAmbient = action.autoAmbient ?: it.autoAmbient, autoAmbientSensitivity = action.sensitivity ?: it.autoAmbientSensitivity)
            }
            return
        }
        val finalAction = action
        worker.execute { runAction(finalAction) }
    }

    fun currentState(): HeadphoneState = StateStore.get(appCtx)

    private fun runAction(action: Action) {
        try {
            if (!ensureConnected()) { onConnectFailed(action); return }
            val s = session ?: return
            when (action) {
                Action.Refresh -> Unit
                Action.Cycle -> sendMode(s, currentState().mode.next())
                is Action.SetMode -> sendMode(s, action.mode)
                is Action.SetAmbient -> {
                    val st = currentState()
                    publish {
                        it.copy(
                            ambientLevel = action.level ?: it.ambientLevel,
                            focusOnVoice = action.focusOnVoice ?: it.focusOnVoice,
                            autoAmbient = action.autoAmbient ?: it.autoAmbient,
                            autoAmbientSensitivity = action.sensitivity ?: it.autoAmbientSensitivity,
                        )
                    }
                    sendMode(s, if (st.mode == AncMode.UNKNOWN) AncMode.AMBIENT else st.mode)
                }
                is Action.SetEqPreset -> {
                    // The speech preset is a curve written into the Manual slot. Going back to Manual
                    // afterwards restores the person's own manual curve, which the speech curve replaced.
                    val bands = when (action.code) {
                        SPEECH -> SPEECH_BANDS
                        EqPresets.MANUAL -> currentState().customBands[EqPresets.MANUAL]
                        else -> null
                    }
                    if (bands != null) {
                        s.send(eqBandsFrame(EqPresets.wireCode(action.code), bands))
                    } else {
                        s.send(byteArrayOf(SonyProtocol.EQEBB_SET_PARAM.toByte(), 0x00, action.code.toByte(), 0x00))
                    }
                    s.request(byteArrayOf(SonyProtocol.EQEBB_GET_PARAM.toByte(), 0x00), SonyProtocol.EQEBB_RET_PARAM, 1000)
                }
                is Action.SetEqBands -> s.send(eqBandsFrame(EqPresets.wireCode(action.code), action.bands))
                is Action.SetBgm -> {
                    if (bgmType >= 0) {
                        val room = currentState().bgmRoom
                        s.send(byteArrayOf(SonyProtocol.AUDIO_SET_PARAM.toByte(), bgmType.toByte(),
                            (if (action.on) 0x00 else 0x01).toByte(), room.toByte()))
                    }
                }
                Action.LoadSettings -> loadSettings(s)
                is Action.Apply -> sendMode(s, action.mode)
                Action.LoadDevices -> loadDevices(s)
                is Action.DeviceOp -> {
                    val b = ByteArray(3 + 17)
                    b[0] = 0x3C; b[1] = devType.toByte(); b[2] = action.op.toByte()
                    val mac = action.mac.toByteArray(Charsets.US_ASCII)
                    for (i in 0 until 17) b[3 + i] = mac.getOrElse(i) { 0 }
                    s.send(b, SonyProtocol.TYPE_COMMAND_2)
                    Thread.sleep(1500)
                    loadDevices(s)
                }
                Action.PairingMode -> s.send(byteArrayOf(0x34, devType.toByte(), 0x01, 0x00), SonyProtocol.TYPE_COMMAND_2)
                Action.FitTest -> runFitTest(s)
                Action.FitCancel -> Unit // handled by the running test loop
                is Action.GestureTraining -> s.send(byteArrayOf(0xF4.toByte(), 0x10, if (action.start) 0x00 else 0x01))
                is Action.SetSetting -> applySetting(s, action.key, action.value)
                is Action.SetBgmRoom -> {
                    if (bgmType >= 0) {
                        val on = currentState().bgmOn
                        s.send(byteArrayOf(SonyProtocol.AUDIO_SET_PARAM.toByte(), bgmType.toByte(),
                            (if (on) 0x00 else 0x01).toByte(), action.room.toByte()))
                    }
                }
                is Action.SetTouchCustom -> {
                    val st = currentState()
                    val map = LinkedHashMap(Touch.custom(st))
                    map[action.preset] = action.acts
                    s.send(Touch.encodeExt(st.touchType, map))
                    Thread.sleep(150)
                    s.request(byteArrayOf(0xFA.toByte(), st.touchType.toByte()), 0xFB, 800)
                }
                Action.PowerOff -> {
                    s.send(byteArrayOf(SonyProtocol.POWER_SET_STATUS.toByte(), 0x03, 0x01))
                }
            }
        } catch (t: Throwable) {
            Log.d("action failed: $t")
            publish { it.copy(pendingMode = null, lastError = appCtx.getString(R.string.err_action)) }
        } finally {
            scheduleDisconnect()
        }
    }

    /** Leaves screens that wait for an answer in a sensible state when we could not connect. */
    private fun onConnectFailed(action: Action) {
        when (action) {
            Action.FitTest -> publish { it.copy(settings = it.settings + (S.FIT_STATE to 3) + (S.FIT_ERR to 0x10)) }
            Action.LoadDevices -> publish { it.copy(devices = emptyList()) }
            Action.LoadSettings -> publish { it.copy(settings = it.settings + (S.LOADED to 1)) }
            else -> Unit
        }
    }

    /** Closes the current connection (e.g. after choosing different headphones). */
    fun dropConnection() {
        worker.execute { session?.close() }
    }

    /** Clears a fit-test state left over from an interrupted run. */
    fun resetFitIfIdle(ctx: Context) {
        init(ctx)
        if (!fitRunning) publish { it.copy(settings = it.settings - S.FIT_STATE - S.FIT_L - S.FIT_R - S.FIT_ERR) }
    }

    /** The earbuds this app talks to (saved choice, or the first Sony earbuds found), or null. */
    fun targetDevice(): BluetoothDevice? = try { findDevice() } catch (_: SecurityException) { null }

    @SuppressLint("MissingPermission")
    private fun findDevice(): BluetoothDevice? {
        val bm = appCtx.getSystemService(BluetoothManager::class.java) ?: return null
        val adapter = bm.adapter ?: return null
        if (!adapter.isEnabled) return null
        val bonded = adapter.bondedDevices ?: return null
        val saved = Settings.deviceAddress(appCtx)
        if (saved != null) bonded.firstOrNull { it.address == saved }?.let { return it }
        return bonded.firstOrNull { (it.name ?: "").contains("1000XM6", ignoreCase = true) }
            ?: bonded.firstOrNull { (it.name ?: "").contains("1000XM", ignoreCase = true) }
            ?: bonded.firstOrNull { d -> d.uuids?.any { it.uuid == SonySession.UUID_V2 } == true }
    }

    private fun ensureConnected(): Boolean {
        if (session?.isOpen == true) return true
        if (!hasPermission(appCtx)) {
            publish { it.copy(link = LinkState.ERROR, pendingMode = null, lastError = appCtx.getString(R.string.err_permission)) }
            return false
        }
        val device = findDevice()
        if (device == null) {
            publish { it.copy(link = LinkState.ERROR, pendingMode = null, lastError = appCtx.getString(R.string.err_no_device)) }
            return false
        }
        publish { it.copy(link = LinkState.CONNECTING, lastError = null) }
        val s = SonySession(device, ::onPayload) { closed -> onSessionClosed(closed) }
        try {
            s.open()
        } catch (e: Exception) {
            Log.d("connect failed: $e")
            publish { it.copy(link = LinkState.ERROR, pendingMode = null, lastError = appCtx.getString(R.string.err_connect)) }
            return false
        }
        session = s
        initialize(s)
        publish { it.copy(link = LinkState.CONNECTED, lastError = null) }
        return true
    }

    private fun initialize(s: SonySession) {
        s.request(byteArrayOf(SonyProtocol.GET_PROTOCOL_INFO.toByte(), 0x00), SonyProtocol.RET_PROTOCOL_INFO)
        val support = s.request(byteArrayOf(SonyProtocol.GET_SUPPORT_FUNCTION.toByte(), 0x00), SonyProtocol.RET_SUPPORT_FUNCTION)
        if (support != null && support.size >= 3) {
            val count = support[2].toInt() and 0xFF
            val fns = HashSet<Int>()
            for (i in 0 until count) {
                val idx = 3 + i * 2
                if (idx < support.size) fns.add(support[idx].toInt() and 0xFF)
            }
            asmType = when {
                SonyProtocol.FN_NC_ASM_DUAL_NA in fns -> SonyProtocol.ASM_DUAL_NC_MODE_SWITCH_NA
                SonyProtocol.FN_NC_ASM_DUAL in fns -> SonyProtocol.ASM_DUAL_NC_MODE_SWITCH
                SonyProtocol.FN_NC_ASM_AUTO in fns -> SonyProtocol.ASM_NC_ASM_AUTO_NC_MODE_SWITCH
                SonyProtocol.FN_ASM_LEVEL in fns -> SonyProtocol.ASM_SEAMLESS
                else -> SonyProtocol.ASM_DUAL_NC_MODE_SWITCH_NA
            }
            batteryDualType = if (SonyProtocol.FN_LR_BATTERY_THD in fns) SonyProtocol.BATTERY_DUAL_THD else SonyProtocol.BATTERY_DUAL
            hasCaseBattery = SonyProtocol.FN_CRADLE_BATTERY_THD in fns || SonyProtocol.FN_CRADLE_BATTERY in fns || fns.isEmpty()
            batteryCaseType = if (SonyProtocol.FN_CRADLE_BATTERY in fns && SonyProtocol.FN_CRADLE_BATTERY_THD !in fns)
                SonyProtocol.BATTERY_CASE else SonyProtocol.BATTERY_CASE_THD
            bgmType = when {
                SonyProtocol.FN_BGM_ERRORCODE in fns -> SonyProtocol.AUDIO_BGM_AND_ERRORCODE
                SonyProtocol.FN_BGM in fns -> SonyProtocol.AUDIO_BGM
                else -> -1
            }
            hasCodec = SonyProtocol.FN_CODEC_INDICATOR in fns
            hasUpscaling = SonyProtocol.FN_UPSCALING_INDICATOR in fns
            val eq = fns.isEmpty() || fns.any { it in SonyProtocol.FN_EQ }
            val bgm = bgmType >= 0
            val stc = SonyProtocol.FN_SMART_TALKING_TYPE2 in fns
            val touchType = when {
                SonyProtocol.FN_ASSIGNABLE_LIMITED in fns -> Touch.TYPE_LIMITED
                SonyProtocol.FN_ASSIGNABLE in fns -> Touch.TYPE_PLAIN
                else -> -1
            }
            publish {
                it.copy(eqSupported = eq, bgmSupported = bgm, stcSupported = stc,
                    touchType = if (touchType >= 0) touchType else it.touchType)
            }
            Log.d("functions: ${fns.sorted().joinToString { String.format("%02X", it) }} -> asm=${String.format("%02X", asmType)}")
        } else {
            Log.d("no support-function reply, assuming WF-1000XM6 defaults")
        }
        publish { it.copy(supportsAutoAmbient = asmType == SonyProtocol.ASM_DUAL_NC_MODE_SWITCH_NA) }

        s.request(byteArrayOf(SonyProtocol.NCASM_GET_PARAM.toByte(), asmType.toByte()), SonyProtocol.NCASM_RET_PARAM)
        s.request(byteArrayOf(SonyProtocol.POWER_GET_STATUS.toByte(), batteryDualType.toByte()), SonyProtocol.POWER_RET_STATUS, 800)
        if (hasCaseBattery) {
            s.request(byteArrayOf(SonyProtocol.POWER_GET_STATUS.toByte(), batteryCaseType.toByte()), SonyProtocol.POWER_RET_STATUS, 800)
        }
        if (currentState().eqSupported) {
            s.request(byteArrayOf(SonyProtocol.EQEBB_GET_PARAM.toByte(), 0x00), SonyProtocol.EQEBB_RET_PARAM, 800)
        }
        if (bgmType >= 0) {
            s.request(byteArrayOf(SonyProtocol.AUDIO_GET_PARAM.toByte(), bgmType.toByte()), SonyProtocol.AUDIO_RET_PARAM, 800)
        }
        if (currentState().stcSupported) {
            s.request(byteArrayOf(0xF6.toByte(), 0x0C), 0xF7, 700)
        }
        if (hasCodec) {
            s.request(byteArrayOf(SonyProtocol.COMMON_GET_STATUS.toByte(), SonyProtocol.STATUS_CODEC.toByte()), SonyProtocol.COMMON_RET_STATUS, 700)
        }
        if (hasUpscaling) {
            s.request(byteArrayOf(SonyProtocol.COMMON_GET_STATUS.toByte(), SonyProtocol.STATUS_UPSCALING.toByte()), SonyProtocol.COMMON_RET_STATUS, 700)
        }
    }

    private fun sendMode(s: SonySession, mode: AncMode) {
        val st = currentState()
        val p = ArrayList<Int>()
        p += SonyProtocol.NCASM_SET_PARAM
        p += asmType
        p += 0x01
        p += if (mode == AncMode.OFF) 0x00 else 0x01
        val noNc = asmType == SonyProtocol.ASM_SEAMLESS || asmType == SonyProtocol.ASM_ON_OFF
        if (!noNc) p += if (mode == AncMode.AMBIENT) 0x01 else 0x00
        if (asmType == SonyProtocol.ASM_NC_ASM_AUTO_NC_MODE_SWITCH) p += 0x02
        p += if (st.focusOnVoice) 0x01 else 0x00
        p += st.ambientLevel.coerceIn(1, 20)
        if (asmType == SonyProtocol.ASM_DUAL_NC_MODE_SWITCH_NA) {
            p += if (st.autoAmbient) 0x01 else 0x00
            p += st.autoAmbientSensitivity
        }
        val bytes = ByteArray(p.size) { p[it].toByte() }
        // The headphones answer a SET with a NTFY carrying the new state
        val reply = s.request(bytes, SonyProtocol.NCASM_NTFY_PARAM, 1200)
        if (reply == null) {
            Log.d("no confirmation, assuming mode applied")
            publish { it.copy(mode = mode, pendingMode = null, updatedAt = System.currentTimeMillis()) }
        }
    }

    private fun onPayload(type: Int, p: ByteArray) {
        val code = p[0].toInt() and 0xFF
        if (type == SonyProtocol.TYPE_COMMAND_2) {
            parseT2(p)
            return
        }
        when (code) {
            SonyProtocol.NCASM_RET_PARAM, SonyProtocol.NCASM_NTFY_PARAM -> parseAsm(p)
            SonyProtocol.POWER_RET_STATUS, SonyProtocol.POWER_NTFY_STATUS -> parseBattery(p)
            SonyProtocol.EQEBB_RET_PARAM, SonyProtocol.EQEBB_NTFY_PARAM -> parseEq(p)
            SonyProtocol.AUDIO_RET_PARAM, SonyProtocol.AUDIO_NTFY_PARAM -> parseAudio(p)
            SonyProtocol.COMMON_RET_STATUS, SonyProtocol.COMMON_NTFY_STATUS -> parseCommonStatus(p)
            0xF7, 0xF9 -> parseSystem(p)
            0xF1 -> if (p.size > 3 && ((p[1].toInt() and 0xFF) == Touch.TYPE_PLAIN || (p[1].toInt() and 0xFF) == Touch.TYPE_LIMITED)) {
                if (Touch.parseCapability(p) != null) {
                    val t = p[1].toInt() and 0xFF
                    publish { it.copy(touchCaps = Touch.hex(p), touchType = t) }
                }
            }
            0xF3, 0xF5 -> if (p.size >= 3 && (p[1].toInt() and 0xFF) == 0x10) putSetting(S.GESTURE_TRAINING to (p[2].toInt() and 0xFF))
            0xFB, 0xFD -> if (p.size >= 4) when (p[1].toInt() and 0xFF) {
                0x06 -> publish {
                    it.copy(settings = it.settings + (S.FIT_L to (p[2].toInt() and 0xFF)) + (S.FIT_R to (p[3].toInt() and 0xFF)))
                }
                0x0C -> putSetting(S.STC_SENS to (p[2].toInt() and 0xFF), S.STC_TIME to (p[3].toInt() and 0xFF))
                Touch.TYPE_PLAIN, Touch.TYPE_LIMITED -> if (Touch.parseExt(p) != null) publish { it.copy(touchExt = Touch.hex(p)) }
            }
            0x27, 0x29 -> parsePowerParam(p)
            0x05 -> parseDeviceInfo(p)
            0xD1 -> parseGsCapability(p)
            0xD7, 0xD9 -> parseGsParam(p)
        }
    }

    private fun parseAsm(p: ByteArray) {
        if (p.size < 3) return
        val type = p[1].toInt() and 0xFF
        if (type == SonyProtocol.ASM_BUTTON) {
            putSetting(S.NC_TOGGLE to (p[2].toInt() and 0xFF))
            return
        }
        if (p.size < 6) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        val noNc = type == SonyProtocol.ASM_SEAMLESS || type == SonyProtocol.ASM_ON_OFF
        val na = type == SonyProtocol.ASM_DUAL_NC_MODE_SWITCH_NA
        val mode = when {
            u[3] == 0 -> AncMode.OFF
            noNc -> AncMode.AMBIENT
            u[4] == 0x01 -> AncMode.AMBIENT
            else -> AncMode.NOISE_CANCELLING
        }
        var i = p.size - if (na) 4 else 2
        val voice = u[i] == 1
        i++
        val level = u[i].takeIf { it in 0..20 } ?: 10
        var auto = false
        var sens = 0
        if (na && p.size >= 9) {
            auto = u[i + 1] == 1
            sens = u[i + 2].takeIf { it in 0..2 } ?: 0
        }
        asmType = type
        publish {
            it.copy(
                mode = mode, focusOnVoice = voice, ambientLevel = level,
                autoAmbient = auto, autoAmbientSensitivity = sens,
                pendingMode = null, link = LinkState.CONNECTED,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    /** EQ set-param with a preset code and its 10 bands (wire values are band + 6). */
    private fun eqBandsFrame(code: Int, bands: List<Int>): ByteArray {
        val b = ByteArray(4 + 10)
        b[0] = SonyProtocol.EQEBB_SET_PARAM.toByte(); b[1] = 0x00; b[2] = code.toByte(); b[3] = 10
        for (i in 0 until 10) b[4 + i] = (bands.getOrElse(i) { 0 }.coerceIn(-6, 6) + 6).toByte()
        return b
    }

    private fun parseEq(p: ByteArray) {
        if (p.size < 4) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        if (u[1] != 0x00) return
        val preset = u[2]
        val count = u[3]
        val bands: List<Int>? = if (count == 10 && p.size >= 14) List(10) { u[4 + it] - 6 } else null
        publish {
            val b = bands ?: it.customBands[preset] ?: EqPresets.byCode(preset)?.defaults ?: it.eqBands
            // The speech curve in the Manual slot is not the person's own manual setting: keep that one
            val own = bands != null && EqPresets.byCode(preset)?.editable == true && !EqPresets.isSpeech(preset, bands)
            val custom = if (own) it.customBands + (preset to bands!!) else it.customBands
            it.copy(eqPreset = preset, eqBands = b, customBands = custom, eqSupported = true)
        }
        // An earlier version's speech curve on the earbuds: replace it with the current one
        if (bands != null && preset == EqPresets.MANUAL && bands in SPEECH_OLD) {
            main.post { execute(appCtx, Action.SetEqPreset(SPEECH)) }
        }
    }

    private fun parseAudio(p: ByteArray) {
        if (p.size < 3) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        if (u[1] == 0x00) { putSetting(S.CONN_PRIOR to u[2]); return }
        if (u[1] == 0x01) { putSetting(S.DSEE to u[2]); return }
        if (u[1] != SonyProtocol.AUDIO_BGM && u[1] != SonyProtocol.AUDIO_BGM_AND_ERRORCODE) return
        if (p.size < 4) return
        publish { it.copy(bgmSupported = true, bgmOn = u[2] == 0x00, bgmRoom = u[3].coerceIn(0, 2)) }
    }

    private fun putSetting(vararg kv: Pair<String, Int>) {
        publish { it.copy(settings = it.settings + kv) }
    }

    private fun parseSystem(p: ByteArray) {
        if (p.size < 3) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        when (u[1]) {
            0x01 -> putSetting(S.AUTO_PAUSE to u[2])
            Touch.TYPE_PLAIN, Touch.TYPE_LIMITED -> if (p.size >= 5 && u[2] >= 2) {
                val t = u[1]
                publish { it.copy(touchType = t, settings = it.settings + (S.TOUCH_L to u[3]) + (S.TOUCH_R to u[4])) }
            }
            0x04 -> putSetting(S.VOICE_ASSIST to u[2])
            0x08 -> if (p.size >= 5) putSetting(S.SELF_VOICE to u[2], S.SELF_VOICE_VOL to u[3], S.CALL_VOL to u[4])
            0x0F -> putSetting(S.HEAD_GESTURE to u[2])
            0x0C -> publish { it.copy(stcSupported = true, settings = it.settings + (S.STC to u[2])) }
            0x06 -> if (p.size >= 4) { fitStatus = u[2]; fitError = u[3] }
            0x10 -> {
                val g = u[2]
                Log.d("head gesture: " + if (g == 0) "nod" else "shake")
                main.post { gestureListeners.forEach { it(g) } }
            }
        }
    }

    private fun parsePowerParam(p: ByteArray) {
        if (p.size < 3) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        when (u[1]) {
            0x05 -> putSetting(S.AUTO_OFF to u[2], S.AUTO_OFF_LAST to (if (p.size >= 4) u[3] else u[2]))
            0x0B -> putSetting(S.BATTERY_SAFE to u[2])
            0x0C -> putSetting(S.CARING_CHARGE to u[2])
        }
    }

    /** [0xD1, slot, type, format, len, name..., len, summary...] */
    private fun parseGsCapability(p: ByteArray) {
        if (p.size < 5) return
        val slot = p[1].toInt() and 0xFF
        if ((p[2].toInt() and 0xFF) != 0x00) return // only on/off settings
        var i = 4
        fun str(): String {
            val len = p.getOrNull(i)?.toInt()?.and(0xFF) ?: return ""
            i++
            val end = (i + len).coerceAtMost(p.size)
            val v = String(p, i, end - i, Charsets.UTF_8)
            i = end
            return v
        }
        val name = str()
        val summary = str()
        if (name.isNotEmpty()) publish { it.copy(gs = it.gs + (slot to (name to summary))) }
    }

    /** [0xD7, slot, type, value] (boolean: ON = 0x00, OFF = 0x01) */
    private fun parseGsParam(p: ByteArray) {
        if (p.size < 4 || (p[2].toInt() and 0xFF) != 0x00) return
        putSetting(S.gsKey(p[1].toInt() and 0xFF) to (p[3].toInt() and 0xFF))
    }

    private fun parseDeviceInfo(p: ByteArray) {
        if (p.size < 4 || (p[1].toInt() and 0xFF) != 0x02) return
        val len = p[2].toInt() and 0xFF
        val end = (3 + len).coerceAtMost(p.size)
        val v = String(p, 3, end - 3, Charsets.US_ASCII).trim()
        if (v.isNotEmpty()) publish { it.copy(fwVersion = v) }
    }

    private fun parseT2(p: ByteArray) {
        if (p.size < 3) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        when (u[0]) {
            0x47, 0x49 -> when (u[1]) {
                0x00, 0x01, 0x02, 0x03 -> putSetting(S.VG_ON to u[2])
                0x20, 0x21 -> putSetting(S.VG_VOL to p[2].toInt()) // signed
            }
            0x37, 0x39 -> when (u[1]) {
                0x01 -> putSetting(S.SRC_SWITCH to u[2])
                0x00, 0x02 -> parseDevices(p)
            }
        }
    }

    private var vgType = 0x01
    private var devType = 0x02
    @Volatile private var fitCancelled = false
    @Volatile private var fitStatus = 0
    @Volatile private var fitError = 0

    private fun loadDevices(s: SonySession) {
        val t2 = SonyProtocol.TYPE_COMMAND_2
        for (t in listOf(devType, if (devType == 0x02) 0x00 else 0x02)) {
            val r = s.request(byteArrayOf(0x36, t.toByte()), 0x37, 1200, t2)
            if (r != null && r.size > 1 && (r[1].toInt() and 0xFF) == t) { devType = t; return }
        }
        publish { it.copy(devices = it.devices ?: emptyList()) }
    }

    private fun parseDevices(p: ByteArray) {
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        val withCod = u[1] == 0x02
        var i = 2
        val count = u.getOrNull(i++) ?: return
        val list = ArrayList<Pair<PeerDevice, Int>>()
        repeat(count) {
            if (i + 17 + 1 > p.size) return
            val mac = String(p, i, 17, Charsets.US_ASCII); i += 17
            val status = u[i++]
            if (withCod) i += 3
            val len = u.getOrNull(i++) ?: return
            if (i + len > p.size) return
            val name = String(p, i, len, Charsets.UTF_8); i += len
            list += PeerDevice(mac, name, status != 0, false) to status
        }
        val playback = u.getOrNull(i) ?: -1
        val devices = list.map { (d, st) -> d.copy(playback = d.connected && st == playback) }
        publish { it.copy(devices = devices) }
    }

    /** Earbud-tip fit test: enter detection mode, start, wait for the result, read it, leave the mode. */
    @Volatile private var fitRunning = false

    private fun runFitTest(s: SonySession) {
        fitRunning = true
        try { runFitTestInner(s) } finally { fitRunning = false }
    }

    private fun runFitTestInner(s: SonySession) {
        fitCancelled = false
        fun fail(code: Int) = publish { it.copy(settings = it.settings + (S.FIT_STATE to 3) + (S.FIT_ERR to code)) }
        s.send(byteArrayOf(0xF4.toByte(), 0x06, 0x01, 0x01))
        Thread.sleep(300)
        fitStatus = 1
        fitError = 0
        s.send(byteArrayOf(0xF8.toByte(), 0x06, 0x00, 0x00, 0xFF.toByte(), 0xFF.toByte()))
        val deadline = System.currentTimeMillis() + 30_000
        var polls = 0
        while (fitStatus <= 1 && System.currentTimeMillis() < deadline && !fitCancelled && s.isOpen) {
            Thread.sleep(600)
            // notifications update fitStatus; poll now and then in case one is missed
            if (++polls % 4 == 0) s.request(byteArrayOf(0xF6.toByte(), 0x06), 0xF7, 1200)
        }
        val status = fitStatus
        val error = fitError
        if (fitCancelled) {
            s.send(byteArrayOf(0xF8.toByte(), 0x06, 0x01, 0x00, 0xFF.toByte(), 0xFF.toByte()))
        } else {
            if (status == 2) {
                val r = s.request(byteArrayOf(0xFA.toByte(), 0x06), 0xFB, 2000)
                if (r != null && r.size >= 4) {
                    publish {
                        it.copy(settings = it.settings + (S.FIT_STATE to 2) +
                            (S.FIT_L to (r[2].toInt() and 0xFF)) + (S.FIT_R to (r[3].toInt() and 0xFF)))
                    }
                } else fail(0x07)
            } else fail(if (error == 0) 0x07 else error)
        }
        s.send(byteArrayOf(0xF4.toByte(), 0x06, 0x00, 0x00))
    }

    /** Reads every device setting the headphones answer to. Unsupported ones simply stay unknown. */
    private fun loadSettings(s: SonySession) {
        fun q(vararg b: Int, reply: Int, t: Int = SonyProtocol.TYPE_COMMAND_1) =
            s.request(ByteArray(b.size) { b[it].toByte() }, reply, 600, t)
        q(0x04, 0x02, reply = 0x05)
        q(0xE6, 0x01, reply = 0xE7)
        q(0xE6, 0x00, reply = 0xE7)
        // Touch sensor: which sets each side can take, the chosen sets, and the custom gestures
        val tt = currentState().touchType
        for (t in listOf(tt, if (tt == Touch.TYPE_LIMITED) Touch.TYPE_PLAIN else Touch.TYPE_LIMITED)) {
            val r = q(0xF6, t, reply = 0xF7)
            if (r != null && r.size > 1 && (r[1].toInt() and 0xFF) == t) {
                q(0xF0, t, reply = 0xF1)
                q(0xFA, t, reply = 0xFB)
                break
            }
        }
        q(0x66, 0x30, reply = 0x67)
        q(0xF6, 0x0F, reply = 0xF7)
        q(0xF6, 0x01, reply = 0xF7)
        q(0xF6, 0x04, reply = 0xF7)
        q(0x26, 0x0B, reply = 0x27)
        q(0x26, 0x0C, reply = 0x27)
        q(0x26, 0x05, reply = 0x27)
        q(0xF6, 0x08, reply = 0xF7)
        // Speak-to-Chat: on/off, then sensitivity + automatic return time
        if (q(0xF6, 0x0C, reply = 0xF7) != null) q(0xFA, 0x0C, reply = 0xFB)
        if (bgmType >= 0) q(0xE6, bgmType, reply = 0xE7)
        // General settings (e.g. capturing your voice during calls on newer models)
        for (slot in 0xD1..0xD4) {
            val cap = q(0xD0, slot, 0x01, reply = 0xD1)
            if (cap != null && cap.size > 2 && (cap[1].toInt() and 0xFF) == slot && (cap[2].toInt() and 0xFF) == 0x00) {
                q(0xD6, slot, reply = 0xD7)
            }
        }
        val t2 = SonyProtocol.TYPE_COMMAND_2
        for (t in listOf(0x01, 0x02, 0x00, 0x03)) {
            val r = q(0x46, t, reply = 0x47, t = t2)
            if (r != null && r.size > 1 && (r[1].toInt() and 0xFF) == t) { vgType = t; break }
        }
        q(0x46, 0x20, reply = 0x47, t = t2)
        q(0x36, 0x01, reply = 0x37, t = t2)
        publish { it.copy(settings = it.settings + (S.LOADED to 1)) }
        Log.d("settings: " + currentState().settings)
    }

    private fun applySetting(s: SonySession, key: String, v: Int) {
        val st = currentState().settings
        fun b(vararg x: Int) = ByteArray(x.size) { x[it].toByte() }
        if (key.startsWith("gs_")) {
            val slot = key.removePrefix("gs_").toIntOrNull() ?: return
            s.send(b(0xD8, slot, 0x00, v))
            Thread.sleep(150)
            s.request(b(0xD6, slot), 0xD7, 800)
            return
        }
        when (key) {
            S.DSEE -> s.send(b(0xE8, 0x01, v))
            S.CONN_PRIOR -> s.send(b(0xE8, 0x00, v))
            S.TOUCH_L -> s.send(b(0xF8, currentState().touchType, 0x02, v, st[S.TOUCH_R] ?: 0x20))
            S.TOUCH_R -> s.send(b(0xF8, currentState().touchType, 0x02, st[S.TOUCH_L] ?: 0x35, v))
            S.NC_TOGGLE -> s.send(b(0x68, 0x30, v))
            S.HEAD_GESTURE -> s.send(b(0xF8, 0x0F, v))
            S.AUTO_PAUSE -> s.send(b(0xF8, 0x01, v))
            S.VOICE_ASSIST -> s.send(b(0xF8, 0x04, v))
            S.BATTERY_SAFE -> s.send(b(0x28, 0x0B, v, 0x00))
            S.CARING_CHARGE -> s.send(b(0x28, 0x0C, v))
            S.AUTO_OFF -> {
                val last = if (v == 0x11) (st[S.AUTO_OFF_LAST] ?: 0x10) else v
                s.send(b(0x28, 0x05, v, last))
            }
            S.SELF_VOICE -> s.send(b(0xF8, 0x08, v, st[S.SELF_VOICE_VOL] ?: 0, st[S.CALL_VOL] ?: 0))
            S.VG_ON -> s.send(b(0x48, vgType, v), SonyProtocol.TYPE_COMMAND_2)
            S.VG_VOL -> s.send(b(0x48, 0x20, v and 0xFF, 0x00), SonyProtocol.TYPE_COMMAND_2)
            S.SRC_SWITCH -> s.send(b(0x38, 0x01, v), SonyProtocol.TYPE_COMMAND_2)
            S.STC -> s.send(b(0xF8, 0x0C, v, S.OFF))
            S.STC_SENS -> s.send(b(0xFC, 0x0C, v, st[S.STC_TIME] ?: 0x01))
            S.STC_TIME -> s.send(b(0xFC, 0x0C, st[S.STC_SENS] ?: 0x00, v))
        }
        // Read the value back so the screen shows what the earbuds actually accepted
        val t1 = SonyProtocol.TYPE_COMMAND_1
        val t2 = SonyProtocol.TYPE_COMMAND_2
        val (query, reply, type) = when (key) {
            S.DSEE -> Triple(b(0xE6, 0x01), 0xE7, t1)
            S.CONN_PRIOR -> Triple(b(0xE6, 0x00), 0xE7, t1)
            S.TOUCH_L, S.TOUCH_R -> Triple(b(0xF6, currentState().touchType), 0xF7, t1)
            S.NC_TOGGLE -> Triple(b(0x66, 0x30), 0x67, t1)
            S.HEAD_GESTURE -> Triple(b(0xF6, 0x0F), 0xF7, t1)
            S.AUTO_PAUSE -> Triple(b(0xF6, 0x01), 0xF7, t1)
            S.VOICE_ASSIST -> Triple(b(0xF6, 0x04), 0xF7, t1)
            S.BATTERY_SAFE -> Triple(b(0x26, 0x0B), 0x27, t1)
            S.CARING_CHARGE -> Triple(b(0x26, 0x0C), 0x27, t1)
            S.AUTO_OFF -> Triple(b(0x26, 0x05), 0x27, t1)
            S.SELF_VOICE -> Triple(b(0xF6, 0x08), 0xF7, t1)
            S.VG_ON -> Triple(b(0x46, vgType), 0x47, t2)
            S.VG_VOL -> Triple(b(0x46, 0x20), 0x47, t2)
            S.SRC_SWITCH -> Triple(b(0x36, 0x01), 0x37, t2)
            S.STC -> Triple(b(0xF6, 0x0C), 0xF7, t1)
            S.STC_SENS, S.STC_TIME -> Triple(b(0xFA, 0x0C), 0xFB, t1)
            else -> return
        }
        Thread.sleep(150)
        s.request(query, reply, 800, type)
    }

    private fun parseCommonStatus(p: ByteArray) {
        if (p.size < 3) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        when (u[1]) {
            SonyProtocol.STATUS_CODEC -> publish { it.copy(codec = u[2]) }
            SonyProtocol.STATUS_UPSCALING -> if (p.size >= 4) publish { it.copy(dseeType = u[2], dseeShown = u[3] != 0) }
        }
    }

    private fun parseBattery(p: ByteArray) {
        if (p.size < 4) return
        val u = IntArray(p.size) { p[it].toInt() and 0xFF }
        fun charging(v: Int) = v == 1 || v == 3
        when (u[1]) {
            SonyProtocol.BATTERY_DUAL, SonyProtocol.BATTERY_DUAL_THD -> if (p.size >= 6) publish {
                it.copy(
                    batteryLeft = if (u[2] > 0) u[2].coerceAtMost(100) else it.batteryLeft,
                    chargingLeft = if (u[2] > 0) charging(u[3]) else it.chargingLeft,
                    batteryRight = if (u[4] > 0) u[4].coerceAtMost(100) else it.batteryRight,
                    chargingRight = if (u[4] > 0) charging(u[5]) else it.chargingRight,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            SonyProtocol.BATTERY_CASE, SonyProtocol.BATTERY_CASE_THD -> publish {
                it.copy(batteryCase = u[2].coerceAtMost(100), chargingCase = charging(u[3]))
            }
            SonyProtocol.BATTERY_SINGLE, SonyProtocol.BATTERY_SINGLE_THD -> publish {
                it.copy(batteryLeft = u[2].coerceAtMost(100), batteryRight = -1)
            }
        }
    }

    private fun onSessionClosed(closed: SonySession) {
        // An older connection closing must not clear a newer one
        if (session !== closed && session != null) return
        session = null
        publish { it.copy(link = LinkState.DISCONNECTED, pendingMode = null) }
        main.post { idleListeners.forEach { it() } }
    }

    private fun scheduleDisconnect() {
        main.removeCallbacks(disconnectRunnable)
        main.postDelayed(disconnectRunnable, if (holders.isEmpty()) LINGER_MS else LINGER_HELD_MS)
    }

    private fun disconnectNow() {
        if (holders.isNotEmpty()) { scheduleDisconnect(); return }
        val s = session
        if (s == null) {
            main.post { idleListeners.forEach { it() } }
            return
        }
        Log.d("idle - releasing connection")
        s.close()
        // onSessionClosed is called by the reader thread
    }

    @Volatile private var lastWidgetKey = ""

    private fun publish(change: (HeadphoneState) -> HeadphoneState) {
        val s = StateStore.update(appCtx, change)
        // Widgets and the tile only show mode, battery and link: skip redraws when those did not change
        val key = "${s.mode}|${s.pendingMode}|${s.link}|${s.batteryLeft}|${s.batteryRight}|${s.batteryCase}|${s.lastError}" +
            "|${s.ambientLevel}|${s.settings[S.STC]}|${s.stcSupported}|${s.codec}|${s.updatedAt / 60_000}"
        val widgetChanged = key != lastWidgetKey
        lastWidgetKey = key
        main.post {
            listeners.forEach { it(s) }
            if (widgetChanged) {
                AncWidgetProvider.updateAll(appCtx)
                try {
                    TileService.requestListeningState(appCtx, ComponentName(appCtx, AncTileService::class.java))
                } catch (_: Exception) {}
            }
        }
    }
}
