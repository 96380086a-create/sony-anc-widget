package com.ancwidget.sony

/**
 * All settings pages, in Hebrew. Texts are written for this app; layout follows the
 * familiar "All device settings" structure (collapsible categories with rows).
 */
object Screens {

    private fun onOffText(v: Int?) = if (S.isOn(v)) "פועל" else "כבוי"

    private val touchPresets = listOf(
        0x35 to "שליטה בקול הסביבה",
        0x20 to "שליטה בניגון",
        0x10 to "שליטה בעוצמה",
        0xFF to "ללא פונקציה",
    )

    private fun touchName(v: Int?) = touchPresets.firstOrNull { it.first == v }?.second
        ?: if (v == null) "—" else "מותאם אישית"

    private val roomNames = listOf("החדר שלי", "סלון", "בית קפה")

    private fun ncToggleText(v: Int?) = when (v) {
        0x01 -> "ביטול רעשים / קול סביבתי / כבוי"
        0x02 -> "ביטול רעשים / קול סביבתי"
        0x03 -> "ביטול רעשים / כבוי"
        0x04 -> "קול סביבתי / כבוי"
        else -> "—"
    }

    private fun voiceAssistText(v: Int?) = when (v) {
        0x30 -> "העוזר הקולי של הטלפון"
        0x31 -> "עוזר דיגיטלי (Google)"
        0x32 -> "Amazon Alexa"
        0xFF -> "ללא"
        null -> "—"
        else -> "אחר"
    }

    private fun autoOffText(v: Int?) = when (v) {
        0x10 -> "כיבוי כשמוציאים את האוזניות"
        0x11 -> "לא לכבות"
        0x00 -> "אחרי 5 דקות"
        0x04 -> "אחרי 15 דקות"
        0x01 -> "אחרי 30 דקות"
        0x02 -> "אחרי שעה"
        0x03 -> "אחרי 3 שעות"
        else -> "—"
    }

    private fun signed(v: Int) = if (v > 0) "+$v" else if (v == 0) "±0" else "$v"

    // ------------------------------------------------------------------ All device settings

    fun allSettings() = Screen("כל הגדרות המכשיר", onShow = { it.exec(AncController.Action.LoadSettings) }) { st ->
        val set = st.settings
        val linked = st.link == LinkState.CONNECTED || st.link == LinkState.CONNECTING
        if (set.isEmpty()) {
            if (linked) loading("טוען את ההגדרות מהאוזניות…")
            else {
                note("כדי לראות ולשנות הגדרות, האוזניות צריכות להיות מחוברות לטלפון.", top = 20)
                button("התחברות לאוזניות") { host.exec(AncController.Action.LoadSettings) }
            }
        }

        section("sound", R.drawable.ic_sec_sound, "איכות צליל / עוצמה") {
            if (st.bgmSupported) row("מצב האזנה", if (st.bgmOn) "מוזיקת רקע" else "רגיל") { host.push(listening()) }
            if (st.eqSupported) row("אקולייזר", ctx.getString((EqPresets.byCode(st.eqPreset) ?: EqPresets.all[0]).name)) { host.openEqualizer() }
            set[S.DSEE]?.let { row("DSEE Extreme", if (it == 0x01) "אוטומטי" else "כבוי") { host.push(dsee()) } }
        }
        section("connection", R.drawable.ic_sec_connection, "חיבור") {
            set[S.CONN_PRIOR]?.let {
                row("איכות חיבור Bluetooth", if (it == 0x00) "עדיפות לאיכות צליל" else "עדיפות לחיבור יציב") { host.push(connection()) }
            }
            set[S.SRC_SWITCH]?.let { row("מעבר בין מכשירי ניגון", if (it == 1) "פועל" else "כבוי") { host.push(sourceSwitch()) } }
            if (set[S.CONN_PRIOR] == null && set[S.SRC_SWITCH] == null) note("אין הגדרות חיבור זמינות.", top = 0)
        }
        section("controls", R.drawable.ic_sec_controls, "שליטה") {
            if (set[S.TOUCH_L] != null) row("פונקציית חיישן המגע",
                "שמאל: ${touchName(set[S.TOUCH_L])}\nימין: ${touchName(set[S.TOUCH_R])}") { host.push(touch()) }
            set[S.NC_TOGGLE]?.let { row("החלפת מצבי קול הסביבה", ncToggleText(it)) { host.push(ncToggle()) } }
            set[S.HEAD_GESTURE]?.let { row("תנועות ראש", onOffText(it)) { host.push(headGesture()) } }
            set[S.AUTO_PAUSE]?.let { row("עצירה כשמוציאים את האוזניות", onOffText(it)) { host.push(autoPause()) } }
        }
        section("voice", R.drawable.ic_sec_voice, "עוזר קולי") {
            set[S.VOICE_ASSIST]?.let { row("עוזר קולי", voiceAssistText(it)) { host.push(voiceAssist()) } }
                ?: note("לא זמין.", top = 0)
        }
        section("battery", R.drawable.ic_sec_battery, "סוללה") {
            set[S.BATTERY_SAFE]?.let { row("חיסכון אוטומטי בסוללה", onOffText(it)) { host.push(batterySafe()) } }
            set[S.CARING_CHARGE]?.let { row("הגנה על הסוללה", onOffText(it)) { host.push(caringCharge()) } }
            set[S.AUTO_OFF]?.let { row("כיבוי אוטומטי", autoOffText(it)) { host.push(autoOff()) } }
        }
        section("calling", R.drawable.ic_sec_call, "שיחות") {
            set[S.SELF_VOICE]?.let { row("שמיעת הקול שלך בשיחה", onOffText(it)) { host.push(selfVoice()) } }
                ?: note("לא זמין.", top = 0)
        }
        section("system", R.drawable.ic_sec_system, "מערכת") {
            row("גרסת WF-1000XM6", st.fwVersion ?: "—")
            set[S.VG_ON]?.let {
                val vol = set[S.VG_VOL]
                row("התראות והנחיה קולית", onOffText(it) + (if (vol != null) " · עוצמה ${signed(vol)}" else "")) { host.push(voiceGuide()) }
            }
        }
    }

    // ------------------------------------------------------------------ Sound

    fun listening() = Screen("מצב האזנה") { st ->
        paragraph("אפשר לשנות את אופן השמעת הצליל לפי מה שמקשיבים לו ולפי המקום שבו נמצאים.")
        spacer(8)
        radio("רגיל", "צליל מאוזן שמתאים לרוב השימושים. במצב הזה אפשר להשתמש באקולייזר וב־DSEE.", !st.bgmOn) {
            host.exec(AncController.Action.SetBgm(false))
        }
        radio("מוזיקת רקע", "הצליל נשמע רך ורחוק יותר, כמו מוזיקה שמתנגנת ברקע ולא מסיחה את הדעת.", st.bgmOn) {
            host.exec(AncController.Action.SetBgm(true))
        }
        if (st.bgmOn) row("מרחק: ${roomNames.getOrElse(st.bgmRoom) { roomNames[0] }}") { host.push(room()) }
        divider(top = 8)
        note("במצב מוזיקת רקע האקולייזר ו־DSEE Extreme לא פעילים.")
    }

    fun room() = Screen("מוזיקת רקע") { st ->
        val ill = listOf(R.drawable.ill_room_mine, R.drawable.ill_room_living, R.drawable.ill_room_cafe)
        image(ill.getOrElse(st.bgmRoom) { ill[0] }, 170)
        paragraph("בחר מאיזה מרחק המוזיקה תישמע. ככל שהמרחב גדול יותר, הצליל מתפזר ונשמע רחוק יותר.")
        spacer(8)
        roomNames.forEachIndexed { i, name ->
            radio(name, null, st.bgmRoom == i) { host.exec(AncController.Action.SetBgmRoom(i)) }
        }
    }

    fun dsee() = Screen("DSEE Extreme") { st ->
        val v = st.settings[S.DSEE]
        paragraph("משחזר פרטים שאבדו בקבצים דחוסים, כמו מוזיקה מסטרימינג, כדי שהצליל יישמע מלא וחד יותר.")
        spacer(8)
        radio("אוטומטי", null, v == 0x01) { host.exec(AncController.Action.SetSetting(S.DSEE, 0x01)) }
        radio("כבוי", null, v == 0x00) { host.exec(AncController.Action.SetSetting(S.DSEE, 0x00)) }
    }

    // ------------------------------------------------------------------ Connection

    fun connection() = Screen("איכות חיבור Bluetooth") { st ->
        val v = st.settings[S.CONN_PRIOR]
        paragraph("קובע אם האוזניות יעדיפו איכות צליל או יציבות כשהן מחוברות ב־Bluetooth.")
        spacer(8)
        radio("עדיפות לאיכות צליל", "חיבור באיכות הגבוהה ביותר שהטלפון והאוזניות תומכים בה. הקודק נבחר אוטומטית.", v == 0x00) {
            host.exec(AncController.Action.SetSetting(S.CONN_PRIOR, 0x00))
        }
        radio("עדיפות לחיבור יציב", "מתאים כשהצליל נקטע לעיתים קרובות.", v == 0x01) {
            host.exec(AncController.Action.SetSetting(S.CONN_PRIOR, 0x01))
        }
    }

    fun sourceSwitch() = Screen("מעבר בין מכשירי ניגון") { st ->
        toggleBox("מעבר בין מכשירי ניגון", st.settings[S.SRC_SWITCH] == 1) {
            host.exec(AncController.Action.SetSetting(S.SRC_SWITCH, if (it) 1 else 0))
        }
        paragraph("כשהאוזניות מחוברות לשני מכשירים, הן עוברות אוטומטית למכשיר שהתחיל לנגן אחרון. אין צורך לעצור קודם את המכשיר השני.")
        paragraph("כדי שהמכשיר המנגן לא יתחלף מעצמו, כבה את ההגדרה.")
    }

    // ------------------------------------------------------------------ Controls

    private var touchSide = 0

    fun touch() = Screen("פונקציית חיישן המגע") { st ->
        val key = if (touchSide == 0) S.TOUCH_L else S.TOUCH_R
        val cur = st.settings[key]
        tabs(listOf("שמאל" to 0, "ימין" to 1), touchSide) { touchSide = it; host.refresh() }
        paragraph("בחר מה יקרה כשנוגעים בחיישן המגע של האוזנייה ה${if (touchSide == 0) "שמאלית" else "ימנית"}.")
        spacer(6)
        val known = touchPresets.any { it.first == cur }
        for ((code, name) in touchPresets) {
            if (code == 0x10 && cur != 0x10) continue // offered only if the earbuds already use it
            radio(name, null, cur == code) { host.exec(AncController.Action.SetSetting(key, code)) }
        }
        if (!known && cur != null) radio("מותאם אישית", "הוגדר באפליקציה אחרת.", true) {}
        divider(top = 6)
        heading("אופן ההפעלה")
        when (cur) {
            0x35 -> {
                gesture(R.drawable.ic_tap1, "נגיעה", "מעבר בין ביטול רעשים לקול סביבתי")
                gesture(R.drawable.ic_hold, "נגיעה ממושכת", "הקשבה מהירה (מנמיך את המוזיקה כל עוד נוגעים)")
            }
            0x20 -> {
                gesture(R.drawable.ic_tap1, "נגיעה", "הפעלה / השהיה", red = touchSide == 1)
                gesture(R.drawable.ic_tap2, "נגיעה כפולה", "השיר הבא", red = touchSide == 1)
                gesture(R.drawable.ic_tap3, "נגיעה משולשת", "השיר הקודם", red = touchSide == 1)
                gesture(R.drawable.ic_hold, "נגיעה ממושכת", "הפעלת העוזר הקולי", red = touchSide == 1)
            }
            0xFF -> note("לא תתבצע פעולה בנגיעה בחיישן.", top = 0)
            else -> note("הפעולות נקבעו בהגדרה מותאמת אישית.", top = 0)
        }
        divider(top = 8)
        heading("שליטה בעוצמה")
        note("נגיעות חוזרות ברצף משנות את עוצמת הקול (ייתכנו מקרים שבהם זה לא פועל).", top = 0)
        gesture(R.drawable.ic_tap4, "נגיעות חוזרות", if (touchSide == 0) "הנמכת העוצמה" else "הגברת העוצמה", red = touchSide == 1)
    }

    fun ncToggle() = Screen("החלפת מצבי קול הסביבה") { st ->
        val v = st.settings[S.NC_TOGGLE]
        var nc = v == 0x01 || v == 0x02 || v == 0x03
        var amb = v == 0x01 || v == 0x02 || v == 0x04
        var off = v == 0x01 || v == 0x03 || v == 0x04
        paragraph("בחר בין אילו מצבים יתבצע המעבר כשנוגעים בחיישן המגע. צריך לבחור לפחות שני מצבים.")
        spacer(6)
        fun commit() {
            val code = when {
                nc && amb && off -> 0x01
                nc && amb -> 0x02
                nc && off -> 0x03
                amb && off -> 0x04
                else -> { host.toast("צריך לבחור לפחות שני מצבים"); return }
            }
            host.exec(AncController.Action.SetSetting(S.NC_TOGGLE, code))
        }
        check("ביטול רעשים", nc) { nc = !nc; commit() }
        check("קול סביבתי", amb) { amb = !amb; commit() }
        check("כבוי", off) { off = !off; commit() }
    }

    fun headGesture() = Screen("תנועות ראש") { st ->
        toggleBox("תנועות ראש", S.isOn(st.settings[S.HEAD_GESTURE])) {
            host.exec(AncController.Action.SetSetting(S.HEAD_GESTURE, S.onOff(it)))
        }
        paragraph("אפשר להגיב בתנועת ראש, בלי לגעת בטלפון או באוזניות:")
        paragraph("• שיחה נכנסת: הנהון עונה לשיחה, ניעור ראש דוחה אותה.", top = 6)
        paragraph("• הודעות מוקראות: ניעור ראש מבטל את ההקראה.", top = 4)
        note("בחלק מהאפליקציות ומערכות ההפעלה ייתכן שלא יהיה אפשר לענות לשיחה בדרך הזו.")
    }

    fun autoPause() = Screen("עצירה כשמוציאים את האוזניות") { st ->
        toggleBox("עצירה כשמוציאים את האוזניות", S.isOn(st.settings[S.AUTO_PAUSE])) {
            host.exec(AncController.Action.SetSetting(S.AUTO_PAUSE, S.onOff(it)))
        }
        paragraph("כשמוציאים אוזנייה מהאוזן, המוזיקה נעצרת. כשמחזירים אותה, הניגון ממשיך מאותה נקודה.")
    }

    // ------------------------------------------------------------------ Voice assistant

    fun voiceAssist() = Screen("עוזר קולי") { st ->
        val v = st.settings[S.VOICE_ASSIST]
        paragraph("בחר איזה עוזר קולי יופעל מהאוזניות.")
        spacer(8)
        radio("העוזר הקולי של הטלפון", "מפעיל את העוזר שמוגדר כברירת מחדל בטלפון.", v == 0x30) {
            host.exec(AncController.Action.SetSetting(S.VOICE_ASSIST, 0x30))
        }
        radio("עוזר דיגיטלי (Google)", "דורש הגדרה של האפליקציה המתאימה בטלפון.", v == 0x31) {
            host.exec(AncController.Action.SetSetting(S.VOICE_ASSIST, 0x31))
        }
        radio("ללא", null, v == 0xFF) { host.exec(AncController.Action.SetSetting(S.VOICE_ASSIST, 0xFF)) }
    }

    // ------------------------------------------------------------------ Battery

    fun batterySafe() = Screen("חיסכון אוטומטי בסוללה") { st ->
        toggleBox("חיסכון אוטומטי בסוללה", S.isOn(st.settings[S.BATTERY_SAFE])) {
            host.exec(AncController.Action.SetSetting(S.BATTERY_SAFE, S.onOff(it)))
        }
        paragraph("כשהסוללה יורדת ל־20%, חלק מהתכונות נכבות כדי שהאוזניות יחזיקו מעמד זמן רב יותר:")
        paragraph("• אקולייזר\n• DSEE Extreme\n• זיהוי דיבור (Speak-to-Chat)\n• שליטה קולית ועוזר קולי", top = 6)
        note("שינוי ידני של אחת מההגדרות האלה מבטל את מצב החיסכון.")
    }

    fun caringCharge() = Screen("הגנה על הסוללה") { st ->
        toggleBox("הגנה על הסוללה", S.isOn(st.settings[S.CARING_CHARGE])) {
            host.exec(AncController.Action.SetSetting(S.CARING_CHARGE, S.onOff(it)))
        }
        paragraph("הטעינה נעצרת לפני שהסוללה מגיעה ל־100%. כך הסוללה נשחקת פחות ומחזיקה יותר שנים.")
        note("נקודת העצירה יכולה להשתנות לפי הטמפרטורה ואופן השימוש.")
    }

    fun autoOff() = Screen("כיבוי אוטומטי") { st ->
        val v = st.settings[S.AUTO_OFF]
        paragraph("האוזניות יכולות להיכבות מעצמן כדי לחסוך בסוללה.")
        spacer(8)
        radio("כיבוי כשמוציאים את האוזניות", "אם האוזניות לא באוזניים במשך זמן מה, הן נכבות. כיבוי ההגדרה מקצר את זמן השימוש בסוללה.", v == 0x10) {
            host.exec(AncController.Action.SetSetting(S.AUTO_OFF, 0x10))
        }
        radio("לא לכבות", null, v == 0x11) { host.exec(AncController.Action.SetSetting(S.AUTO_OFF, 0x11)) }
    }

    // ------------------------------------------------------------------ Calling

    fun selfVoice() = Screen("שמיעת הקול שלך בשיחה") { st ->
        toggleBox("שמיעת הקול שלך בשיחה", S.isOn(st.settings[S.SELF_VOICE])) {
            host.exec(AncController.Action.SetSetting(S.SELF_VOICE, S.onOff(it)))
        }
        paragraph("בזמן שיחה תשמע גם את הקול שלך, כך שקל יותר לדבר בעוצמה טבעית.")
        note("אם הקול שלך נשמע חזק מדי או שרעשי הרקע מפריעים, כבה את ההגדרה.")
    }

    // ------------------------------------------------------------------ System

    fun voiceGuide() = Screen("התראות והנחיה קולית") { st ->
        paragraph("צלילי התראה והודעות קוליות מהאוזניות (למשל מצב סוללה וחיבור). גם כשההגדרה כבויה, הודעות חשובות ימשיכו להישמע.", top = 8)
        toggleBox("התראות והנחיה קולית", S.isOn(st.settings[S.VG_ON])) {
            host.exec(AncController.Action.SetSetting(S.VG_ON, S.onOff(it)))
        }
        st.settings[S.VG_VOL]?.let { vol ->
            heading("עוצמה")
            steps(-2, 2, vol) { host.exec(AncController.Action.SetSetting(S.VG_VOL, it)) }
        }
    }
}
