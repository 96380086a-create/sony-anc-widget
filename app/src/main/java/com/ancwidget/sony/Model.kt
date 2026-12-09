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
)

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
            .apply()
        return s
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
