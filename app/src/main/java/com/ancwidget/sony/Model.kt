package com.ancwidget.sony

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class AncMode(val code: Int) {
    NOISE_CANCELLING(1), AMBIENT(2), OFF(0), UNKNOWN(-1);

    fun next(): AncMode = when (this) {
        NOISE_CANCELLING -> AMBIENT
        AMBIENT -> OFF
        else -> NOISE_CANCELLING
    }

    companion object {
        fun of(code: Int) = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** Equalizer presets as shown in Sound Connect for WF-1000XM6, with their wire codes. */
data class EqPreset(val code: Int, val name: Int, val desc: Int, val defaults: List<Int>, val editable: Boolean = false)

object EqPresets {
    private val flat = List(10) { 0 }
    val all = listOf(
        EqPreset(0x00, R.string.eq_off, 0, flat),
        EqPreset(0x30, R.string.eq_heavy, R.string.eq_heavy_desc, listOf(4, 4, -1, -1, 0, 0, 0, 0, 0, 0)),
        EqPreset(0x31, R.string.eq_clear, R.string.eq_clear_desc, listOf(0, 0, 0, 0, 0, 0, 0, 2, 2, 3)),
        EqPreset(0x32, R.string.eq_hard, R.string.eq_hard_desc, listOf(4, 4, -1, -1, 0, 0, 0, 2, 2, 3)),
        EqPreset(0x33, R.string.eq_soft, R.string.eq_soft_desc, listOf(-3, -2, -1, 1, 1, 1, 0, 0, -2, -3)),
        EqPreset(SPEECH, R.string.eq_speech, R.string.eq_speech_desc, SPEECH_BANDS),
        EqPreset(0x20, R.string.eq_game, R.string.eq_game_desc, listOf(-6, -2, 2, 3, 1, -1, 1, 3, 0, -2)),
        EqPreset(0xA0, R.string.eq_manual, R.string.eq_manual_desc, flat, editable = true),
        EqPreset(0xA1, R.string.eq_custom1, R.string.eq_custom_desc, flat, editable = true),
        EqPreset(0xA2, R.string.eq_custom2, R.string.eq_custom_desc, flat, editable = true),
    )
    const val MANUAL = 0xA0
    val bandLabels = listOf("31", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    fun byCode(code: Int) = all.firstOrNull { it.code == code }
    fun indexOf(code: Int) = all.indexOfFirst { it.code == code }.coerceAtLeast(0)

    /** The preset the earbuds are on now, telling the speech curve apart from other manual settings. */
    fun current(st: HeadphoneState): EqPreset =
        if (isSpeech(st.eqPreset, st.eqBands)) byCode(SPEECH)!! else byCode(st.eqPreset) ?: all[0]

    /** Bands to draw for the current preset. */
    fun currentBands(st: HeadphoneState): List<Int> {
        val p = current(st)
        return if (p.code == st.eqPreset) st.eqBands else p.defaults
    }

    fun isSpeech(code: Int, bands: List<Int>) = code == MANUAL && (bands == SPEECH_BANDS || bands in SPEECH_OLD)

    /** Code sent to the earbuds: the speech preset lives in the Manual slot. */
    fun wireCode(code: Int) = if (code == SPEECH) MANUAL else code
}

/**
 * Speech preset (lessons, lectures, podcasts), on the earbuds' ±6 band scale
 * 31, 63, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz.
 *
 * v2 (after listening on the earbuds: the first curve sounded too soft): more presence at 1–4 kHz,
 * 500 Hz back to neutral, and the top no longer rolled off, so words come through crisp.
 *
 * Built in two layers:
 * 1. Undo the WF-1000XM6's own tilt. Its stock tuning is warm, with a bass shelf below ~500 Hz that
 *    grows by a few dB with noise cancelling on, a dip near 700 Hz and some extra 4–8 kHz.
 * 2. Shape for the voice. Nothing useful for speech lies under ~80 Hz; voices sit at 85–255 Hz with
 *    vowels up to ~2 kHz; intelligibility peaks around 2 kHz (consonants), with 1 and 4 kHz next;
 *    sibilance and recording hiss live at 8 kHz and up.
 *
 * Result: sub-bass removed, the boomy shelf brought back to neutral (body of the voice kept),
 * a gentle lift at 1–2 kHz for clear words, and 8–16 kHz softened so long listening stays easy.
 */
const val SPEECH = 0x1A0
val SPEECH_BANDS = listOf(-6, -5, -3, -2, 0, 2, 4, 3, 1, 0)

/** Earlier speech curves still sitting in the earbuds' Manual slot; upgraded when seen. */
val SPEECH_OLD = listOf(listOf(-6, -4, -2, -2, -1, 1, 3, 1, -1, -1))

enum class LinkState { DISCONNECTED, CONNECTING, CONNECTED, ERROR }

/** Snapshot of everything we know about the headphones (persisted for widgets / tile). */
data class HeadphoneState(
    val mode: AncMode = AncMode.UNKNOWN,
    val ambientLevel: Int = 10,
    val focusOnVoice: Boolean = false,
    val autoAmbient: Boolean = false,
    val autoAmbientSensitivity: Int = 0,
    val supportsAutoAmbient: Boolean = true,
    val batteryLeft: Int = -1,
    val batteryRight: Int = -1,
    val batteryCase: Int = -1,
    val chargingLeft: Boolean = false,
    val chargingRight: Boolean = false,
    val chargingCase: Boolean = false,
    val link: LinkState = LinkState.DISCONNECTED,
    val pendingMode: AncMode? = null,
    val lastError: String? = null,
    val updatedAt: Long = 0L,
    // Equalizer
    val eqSupported: Boolean = true,
    val eqPreset: Int = -1,
    val eqBands: List<Int> = List(10) { 0 },
    val customBands: Map<Int, List<Int>> = emptyMap(),
    // Listening mode (Background Music)
    val bgmSupported: Boolean = false,
    val stcSupported: Boolean = false,
    /** Touch sensor: what the earbuds offer (raw capability), the custom gestures (raw ext param) and the type used. */
    val touchCaps: String = "",
    val touchExt: String = "",
    val touchType: Int = 0x03,
    val bgmOn: Boolean = false,
    val bgmRoom: Int = 0,
    // Codec / DSEE indicator
    val codec: Int = -1,
    val dseeType: Int = -1,
    val dseeShown: Boolean = false,
    /** Device settings read from the headphones (key -> raw value). Missing key = not supported / unknown. */
    val settings: Map<String, Int> = emptyMap(),
    val fwVersion: String? = null,
    /** Devices the earbuds know (connected and paired), read on demand. */
    val devices: List<PeerDevice>? = null,
    /** General settings the earbuds describe themselves: slot (0xD1..0xD4) -> name / summary. */
    val gs: Map<Int, Pair<String, String>> = emptyMap(),
)

data class PeerDevice(val mac: String, val name: String, val connected: Boolean, val playback: Boolean)

object StateStore {
    private const val PREFS = "anc_state"
    @Volatile private var cached: HeadphoneState? = null

    fun get(ctx: Context): HeadphoneState {
        cached?.let { return it }
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val s = HeadphoneState(
            mode = AncMode.of(p.getInt("mode", -1)),
            ambientLevel = p.getInt("ambientLevel", 10),
            focusOnVoice = p.getBoolean("focusOnVoice", false),
            autoAmbient = p.getBoolean("autoAmbient", false),
            autoAmbientSensitivity = p.getInt("autoAmbientSens", 0),
            supportsAutoAmbient = p.getBoolean("supportsAutoAmbient", true),
            batteryLeft = p.getInt("batL", -1),
            batteryRight = p.getInt("batR", -1),
            batteryCase = p.getInt("batC", -1),
            chargingLeft = p.getBoolean("chgL", false),
            chargingRight = p.getBoolean("chgR", false),
            chargingCase = p.getBoolean("chgC", false),
            link = LinkState.DISCONNECTED,
            updatedAt = p.getLong("updatedAt", 0L),
            eqSupported = p.getBoolean("eqSupported", true),
            eqPreset = p.getInt("eqPreset", -1),
            eqBands = decodeBands(p.getString("eqBands", null)) ?: List(10) { 0 },
            customBands = listOf(0xA0, 0xA1, 0xA2).mapNotNull { c ->
                decodeBands(p.getString("custom_$c", null))?.let { c to it }
            }.toMap(),
            bgmSupported = p.getBoolean("bgmSupported", false),
            stcSupported = p.getBoolean("stcSupported", false),
            touchCaps = p.getString("touchCaps", "") ?: "",
            touchExt = p.getString("touchExt", "") ?: "",
            touchType = p.getInt("touchType", 0x03),
            bgmOn = p.getBoolean("bgmOn", false),
            bgmRoom = p.getInt("bgmRoom", 0),
            codec = p.getInt("codec", -1),
            dseeType = p.getInt("dseeType", -1),
            dseeShown = p.getBoolean("dseeShown", false),
            settings = decodeSettings(p.getString("settings", null)),
            fwVersion = p.getString("fwVersion", null),
            gs = decodeGs(p.getString("gs", null)),
        )
        cached = s
        return s
    }

    @Synchronized
    fun update(ctx: Context, change: (HeadphoneState) -> HeadphoneState): HeadphoneState {
        val s = change(get(ctx))
        cached = s
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("mode", s.mode.code)
            .putInt("ambientLevel", s.ambientLevel)
            .putBoolean("focusOnVoice", s.focusOnVoice)
            .putBoolean("autoAmbient", s.autoAmbient)
            .putInt("autoAmbientSens", s.autoAmbientSensitivity)
            .putBoolean("supportsAutoAmbient", s.supportsAutoAmbient)
            .putInt("batL", s.batteryLeft)
            .putInt("batR", s.batteryRight)
            .putInt("batC", s.batteryCase)
            .putBoolean("chgL", s.chargingLeft)
            .putBoolean("chgR", s.chargingRight)
            .putBoolean("chgC", s.chargingCase)
            .putLong("updatedAt", s.updatedAt)
            .putBoolean("eqSupported", s.eqSupported)
            .putInt("eqPreset", s.eqPreset)
            .putString("eqBands", s.eqBands.joinToString(","))
            .also { e -> for ((c, b) in s.customBands) e.putString("custom_$c", b.joinToString(",")) }
            .putBoolean("bgmSupported", s.bgmSupported)
            .putBoolean("stcSupported", s.stcSupported)
            .putString("touchCaps", s.touchCaps)
            .putString("touchExt", s.touchExt)
            .putInt("touchType", s.touchType)
            .putBoolean("bgmOn", s.bgmOn)
            .putInt("bgmRoom", s.bgmRoom)
            .putInt("codec", s.codec)
            .putInt("dseeType", s.dseeType)
            .putBoolean("dseeShown", s.dseeShown)
            .putString("settings", s.settings.entries.joinToString(";") { "${it.key}=${it.value}" })
            .putString("fwVersion", s.fwVersion)
            .putString("gs", s.gs.entries.joinToString("\u0001") { "${it.key}\u0002${it.value.first}\u0002${it.value.second}" })
            .apply()
        return s
    }
}

private fun decodeGs(v: String?): Map<Int, Pair<String, String>> =
    v?.split("\u0001")?.mapNotNull { e ->
        val p = e.split("\u0002")
        if (p.size < 3) null else (p[0].toIntOrNull() ?: return@mapNotNull null) to (p[1] to p[2])
    }?.toMap() ?: emptyMap()

private fun decodeSettings(v: String?): Map<String, Int> =
    v?.split(";")?.mapNotNull { e ->
        val i = e.indexOf('=')
        if (i <= 0) null else e.substring(0, i) to (e.substring(i + 1).toIntOrNull() ?: return@mapNotNull null)
    }?.toMap() ?: emptyMap()

/** Keys of the device settings map, and helpers for Sony's on/off encoding (ON = 0x00, OFF = 0x01). */
object S {
    const val DSEE = "dsee"
    const val CONN_PRIOR = "connPrior"
    const val TOUCH_L = "touchL"
    const val TOUCH_R = "touchR"
    const val NC_TOGGLE = "ncToggle"
    const val HEAD_GESTURE = "headGesture"
    const val AUTO_PAUSE = "autoPause"
    const val VOICE_ASSIST = "voiceAssist"
    const val BATTERY_SAFE = "batterySafe"
    const val CARING_CHARGE = "caringCharge"
    const val AUTO_OFF = "autoOff"
    const val AUTO_OFF_LAST = "autoOffLast"
    const val SELF_VOICE = "selfVoice"
    const val SELF_VOICE_VOL = "selfVoiceVol"
    const val CALL_VOL = "callVol"
    const val VG_ON = "vgOn"
    const val VG_VOL = "vgVol"
    const val SRC_SWITCH = "srcSwitch"
    const val STC = "stc"              // Speak-to-Chat on/off
    const val STC_SENS = "stcSens"     // 0 auto, 1 high, 2 low
    const val STC_TIME = "stcTime"     // 0 short, 1 standard, 2 long, 3 never
    const val LOADED = "_loaded"
    const val GESTURE_TRAINING = "gestTraining" // 0 = practice mode on, 1 = off
    fun gsKey(slot: Int) = "gs_$slot"
    const val FIT_STATE = "fitState"   // 0 idle, 1 measuring, 2 done, 3 failed
    const val FIT_L = "fitL"           // 0 good, 1 poor
    const val FIT_R = "fitR"
    const val FIT_ERR = "fitErr"
    const val ON = 0x00
    const val OFF = 0x01
    fun isOn(v: Int?) = v == ON
    fun onOff(b: Boolean) = if (b) ON else OFF
}

private fun decodeBands(v: String?): List<Int>? =
    v?.split(",")?.mapNotNull { it.trim().toIntOrNull() }?.takeIf { it.size == 10 }

/** Which shortcut cards the home screen shows, and in what order. */
object HomeCards {
    const val ANC = "anc"
    const val EQ = "eq"
    const val LISTENING = "listening"
    const val STC = "stc"
    const val ADAPTIVE = "adaptive"
    val defaults = listOf(ANC, EQ, LISTENING, STC, ADAPTIVE)
    private const val PREFS = "home_cards"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun order(ctx: Context): List<String> {
        val saved = prefs(ctx).getString("order", null)?.split(",")?.filter { it in defaults }.orEmpty()
        return (saved + defaults).distinct()
    }

    fun hidden(ctx: Context): Set<String> = prefs(ctx).getStringSet("hidden", null)?.toSet().orEmpty()

    fun toggle(ctx: Context, key: String) {
        val h = hidden(ctx).toMutableSet()
        if (!h.remove(key)) h.add(key)
        prefs(ctx).edit().putStringSet("hidden", h).apply()
    }

    fun move(ctx: Context, key: String, delta: Int) {
        val o = order(ctx).toMutableList()
        val i = o.indexOf(key)
        val j = i + delta
        if (i < 0 || j !in o.indices) return
        o[i] = o[j]; o[j] = key
        prefs(ctx).edit().putString("order", o.joinToString(",")).apply()
    }

    fun reset(ctx: Context) {
        prefs(ctx).edit().clear().apply()
    }
}

object Settings {
    private const val PREFS = "anc_settings"
    fun deviceAddress(ctx: Context): String? =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("device", null)

    fun setDeviceAddress(ctx: Context, address: String?) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("device", address).apply()
    }
}

/** Small in-memory log, shown in the app to help troubleshooting. */
object Log {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun d(msg: String) {
        android.util.Log.d("SonyAnc", msg)
        lines.addLast(fmt.format(Date()) + "  " + msg)
        while (lines.size > 300) lines.removeFirst()
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")
}
