package com.ancwidget.sony

/**
 * Touch sensor assignment, as the earbuds describe it.
 *
 * - Capability (0xF0/0xF1): for each side, the function sets ("presets") it can take, what every gesture does
 *   in each set, and for the "custom" set which functions each gesture may be given.
 * - Param (0xF6/0xF7/0xF8): the preset currently chosen for the left and the right side.
 * - Ext param (0xFA/0xFB/0xFC): the gestures chosen for the custom sets.
 *
 * Newer models use inquired type 0x0E ("with limitation"), older ones 0x03; the format is the same.
 */
object Touch {
    const val TYPE_PLAIN = 0x03
    const val TYPE_LIMITED = 0x0E

    // Gestures
    const val TAP = 0x00
    const val DOUBLE_TAP = 0x01
    const val TRIPLE_TAP = 0x02
    const val REPEAT_TAP = 0x03
    const val TAP_HOLD = 0x10
    const val DOUBLE_TAP_HOLD = 0x11
    const val LONG_PRESS = 0x21
    const val LONG_PRESS_DURING = 0x22

    const val PRESET_NONE = 0xFF

    data class Act(val action: Int, val function: Int)
    data class Customizable(val action: Int, val default: Int, val options: List<Int>)
    data class Preset(val preset: Int, val actions: List<Act>, val custom: List<Customizable>) {
        val isCustom get() = custom.isNotEmpty()
    }
    data class Key(val key: Int, val type: Int, val defaultPreset: Int, val presets: List<Preset>)

    private class Reader(val b: ByteArray, var i: Int) {
        fun u(): Int {
            if (i >= b.size) throw IndexOutOfBoundsException()
            return b[i++].toInt() and 0xFF
        }
    }

    /** [0xF1, type, keyCount, keys...] */
    fun parseCapability(p: ByteArray): List<Key>? = try {
        val r = Reader(p, 2)
        val keys = ArrayList<Key>()
        repeat(r.u()) {
            val key = r.u(); val type = r.u(); val def = r.u()
            val presets = ArrayList<Preset>()
            repeat(r.u()) {
                val preset = r.u()
                val nActions = r.u()
                val nCustom = r.u()
                val actions = List(nActions) { Act(r.u(), r.u()) }
                val custom = List(nCustom) {
                    val action = r.u(); val d = r.u()
                    Customizable(action, d, List(r.u()) { r.u() })
                }
                presets += Preset(preset, actions, custom)
            }
            keys += Key(key, type, def, presets)
        }
        keys
    } catch (e: Exception) {
        Log.d("touch capability not understood: $e")
        null
    }

    /** [0xFB, type, count, {preset, n, {action, function} * n} * count] → preset → gestures */
    fun parseExt(p: ByteArray): Map<Int, List<Act>>? = try {
        val r = Reader(p, 2)
        val out = LinkedHashMap<Int, List<Act>>()
        repeat(r.u()) {
            val preset = r.u()
            out[preset] = List(r.u()) { Act(r.u(), r.u()) }
        }
        out
    } catch (e: Exception) {
        Log.d("touch custom settings not understood: $e")
        null
    }

    fun encodeExt(type: Int, map: Map<Int, List<Act>>): ByteArray {
        val b = ArrayList<Int>()
        b += 0xFC; b += type; b += map.size
        for ((preset, acts) in map) {
            b += preset; b += acts.size
            for (a in acts) { b += a.action; b += a.function }
        }
        return ByteArray(b.size) { b[it].toByte() }
    }

    fun hex(b: ByteArray) = b.joinToString("") { String.format(java.util.Locale.US, "%02X", it.toInt() and 0xFF) }
    fun unhex(s: String): ByteArray? = if (s.isEmpty() || s.length % 2 != 0) null else try {
        ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    } catch (_: Exception) { null }

    fun keys(st: HeadphoneState): List<Key> = unhex(st.touchCaps)?.let { parseCapability(it) }.orEmpty()
    fun custom(st: HeadphoneState): Map<Int, List<Act>> = unhex(st.touchExt)?.let { parseExt(it) }.orEmpty()

    /** What a gesture does right now in a custom set (saved choice, or the default). */
    fun customFunction(st: HeadphoneState, preset: Int, c: Customizable): Int =
        custom(st)[preset]?.firstOrNull { it.action == c.action }?.function ?: c.default

    // ------------------------------------------------------------------ Hebrew names

    fun presetName(p: Int?): String = when (p) {
        0x00 -> "שליטה בקול הסביבה"
        0x35, 0x43 -> "שליטה בקול הסביבה / גישה מהירה"
        0x45 -> "שליטה בקול הסביבה + מיקרופון"
        0x47 -> "שליטה בקול הסביבה / מצב האזנה"
        0x46 -> "מצב האזנה / גישה מהירה"
        0x20, 0x22 -> "שליטה בניגון"
        0x21 -> "מעבר בין שירים"
        0x10 -> "שליטה בעוצמה"
        0x30 -> "העוזר הקולי של הטלפון"
        0x31, 0x39 -> "Google Assistant"
        0x32, 0x40 -> "Amazon Alexa"
        0x36, 0x42 -> "גישה מהירה"
        0x38 -> "Microsoft Teams"
        0x70 -> "איזון משחק / שיחה"
        0x71, 0x72 -> "מותאם אישית"
        0xFF -> "ללא פונקציה"
        null -> "—"
        else -> "הגדרה נוספת"
    }

    fun actionName(a: Int): String = when (a) {
        TAP -> "נגיעה"
        DOUBLE_TAP -> "נגיעה כפולה"
        TRIPLE_TAP -> "שלוש נגיעות"
        REPEAT_TAP -> "נגיעות חוזרות"
        TAP_HOLD -> "נגיעה ממושכת"
        DOUBLE_TAP_HOLD -> "נגיעה כפולה ממושכת"
        LONG_PRESS, LONG_PRESS_DURING -> "לחיצה ארוכה"
        else -> "תנועה אחרת"
    }

    fun actionIcon(a: Int): Int = when (a) {
        TAP -> R.drawable.ic_tap1
        DOUBLE_TAP -> R.drawable.ic_tap2
        TRIPLE_TAP -> R.drawable.ic_tap3
        REPEAT_TAP -> R.drawable.ic_tap4
        else -> R.drawable.ic_hold
    }

    fun functionName(f: Int): String = when (f) {
        0x00 -> "ללא פעולה"
        0x01 -> "ביטול רעשים / קול סביבתי / כבוי"
        0x02 -> "ביטול רעשים / קול סביבתי"
        0x03 -> "ביטול רעשים / כבוי"
        0x04 -> "קול סביבתי / כבוי"
        0x10 -> "הקשבה מהירה (מנמיך את המוזיקה כל עוד נוגעים)"
        0x11 -> "כיול ביטול הרעשים"
        0x20 -> "ניגון / השהיה"
        0x21 -> "השיר הבא"
        0x22 -> "השיר הקודם"
        0x23 -> "הגברת העוצמה"
        0x24 -> "הנמכת העוצמה"
        0x30 -> "הפעלת העוזר הקולי"
        0x31 -> "הקראת התראות"
        0x32 -> "דיבור עם Google Assistant"
        0x33 -> "עצירת Google Assistant"
        0x34 -> "ביטול קלט קולי"
        0x36 -> "ביטול העוזר הקולי"
        0x37 -> "דיבור עם Alexa"
        0x38 -> "ביטול Alexa"
        0x3A -> "השיר הבא / סיום Gemini Live"
        0x3B -> "השיר הקודם / סיום Gemini Live"
        0x42 -> "הפעלת Spotify"
        0x43 -> "גישה מהירה 1"
        0x44 -> "גישה מהירה 2"
        0x47, 0x48 -> "Microsoft Teams"
        0x50, 0x51, 0x52, 0x53, 0x54, 0x55, 0x56 -> "מעבר בין מצבי קול הסביבה"
        0x57 -> "הגדרת קול הסביבה"
        0x58 -> "קול רגיל / הדגשת דיבור"
        0x59 -> "החלפת מצב האזנה"
        0x70 -> "השתקת המיקרופון"
        0x71 -> "הגברת קול המשחק"
        0x72 -> "הגברת קול השיחה"
        else -> "פעולה אחרת"
    }

    /** True when a tap switches ambient sound modes (the cycle is set on its own screen). */
    fun switchesModes(f: Int) = f in 0x01..0x04 || f in 0x50..0x56
}
