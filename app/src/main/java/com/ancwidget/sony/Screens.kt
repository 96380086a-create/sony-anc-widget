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

    private fun touchName(v: Int?) = Touch.presetName(v)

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

    /** Hebrew name for a general setting the earbuds describe by identifier. */
    private fun gsTitle(name: String): String = when {
        name.contains("SIDETONE", true) -> "שמיעת הקול שלך בשיחה"
        name.contains("MIC", true) -> "הפעלת המיקרופון מהאוזניות"
        else -> name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }

    private fun gsGroup(name: String) = when {
        name.contains("SIDETONE", true) -> "calling"
        name.contains("MIC", true) -> "controls"
        else -> "system"
    }

    private fun Ui.gsRows(st: HeadphoneState, group: String): Int {
        var n = 0
        for ((slot, ns) in st.gs.toSortedMap()) {
            val v = st.settings[S.gsKey(slot)] ?: continue
            if (gsGroup(ns.first) != group) continue
            row(gsTitle(ns.first), onOffText(v)) { host.push(generalSetting(slot, gsTitle(ns.first))) }
            n++
        }
        return n
    }

    private fun generalSetting(slot: Int, title: String = "הגדרה") = Screen(title) { st ->
        val (name, summary) = st.gs[slot] ?: ("" to "")
        val key = S.gsKey(slot)
        toggleBox(gsTitle(name), S.isOn(st.settings[key])) {
            host.exec(AncController.Action.SetSetting(key, S.onOff(it)))
        }
        when {
            name.contains("SIDETONE", true) -> {
                paragraph("בזמן שיחה תשמע גם את הקול שלך, כך שקל יותר לדבר בעוצמה טבעית.")
                note("אם הקול שלך נשמע חזק מדי או שרעשי הרקע מפריעים, כבה את ההגדרה.")
            }
            name.contains("MIC", true) -> {
                paragraph("מאפשר להשתיק את המיקרופון ולהפעיל אותו מחדש בזמן שיחה, בנגיעה כפולה בחיישן המגע.")
                note("ייתכן שמצב ההשתקה לא יוצג באפליקציות שיחה או ישיבות. אם לנגיעה הכפולה לא מוגדרת פעולה, ההשתקה לא תפעל.")
            }
            summary.isNotEmpty() && !summary.contains('_') -> paragraph(summary)
        }
    }

    private fun signed(v: Int) = if (v > 0) "+$v" else if (v == 0) "±0" else "$v"

    // ------------------------------------------------------------------ All device settings

    val sectionKeys = listOf("sound", "ambient", "adaptive", "connection", "controls", "voice", "wearing", "battery", "calling", "system")

    /** Opens a screen by name (used by the automatic screenshots). */
    fun byName(name: String): Screen? = when (name) {
        "all" -> allSettings()
        "autoAmbient" -> autoAmbient()
        "stc" -> speakToChat()
        "editHome" -> editHome()
        "listening" -> listening()
        "room" -> room()
        "dsee" -> dsee()
        "connection" -> connection()
        "sourceSwitch" -> sourceSwitch()
        "touch" -> { touchSide = 0; touch() }
        "touchR" -> { touchSide = 1; touch() }
        "ncToggle" -> ncToggle()
        "headGesture" -> headGesture()
        "autoPause" -> autoPause()
        "voiceAssist" -> voiceAssist()
        "batterySafe" -> batterySafe()
        "caringCharge" -> caringCharge()
        "autoOff" -> autoOff()
        "selfVoice" -> selfVoice()
        "voiceGuide" -> voiceGuide()
        "adaptive" -> adaptive()
        "activity" -> activity(Adaptive.Activity.entries[1])
        "findEq" -> findEq()
        "fitTest" -> fitTest()
        "devices" -> devices()
        "gestureTest" -> gestureTest()
        "gs" -> generalSetting(0xD1, gsTitle("SIDETONE_SETTING"))
        "widgets" -> widgetPreview(offline = false)
        "widgetsOff" -> widgetPreview(offline = true)
        "about" -> about()
        else -> null
    }

    fun about() = Screen("אודות") { _ ->
        image(R.mipmap.ic_launcher, 96)
        title(ctx.getString(R.string.app_name), top = 4)
        note("גרסה ${Updater.currentVersionName(ctx)}", top = 2)
        paragraph("שליטה באוזניות WF-1000XM6 מהטלפון, מהווידג'ט ומלוח ההגדרות המהירות. האפליקציה אינה של Sony ואינה קשורה אליה.")
        heading("גופן")
        paragraph("הטקסט באפליקציה מוצג בגופן Heebo, שמופץ ברישיון SIL Open Font License 1.1.", top = 4)
        val license = try {
            ctx.resources.openRawResource(R.raw.ofl_heebo).bufferedReader().use { it.readText() }
        } catch (_: Exception) { "" }
        if (license.isNotEmpty()) {
            note(license, top = 10)
        }
    }

    private fun widgetPreview(offline: Boolean) = Screen("וידג'טים") { _ ->
        val d = ctx.resources.displayMetrics.density
        val names = listOf("1×1", "2×1", "4×1", "2×2", "4×2", "4×3",
            "1×1 – לא מחובר", "4×1 – לא מחובר", "2×2 – לא מחובר", "4×2 – לא מחובר")
        fun show(night: Boolean) {
            val cfg = android.content.res.Configuration(ctx.resources.configuration)
            cfg.uiMode = (cfg.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (night) android.content.res.Configuration.UI_MODE_NIGHT_YES else android.content.res.Configuration.UI_MODE_NIGHT_NO)
            val tctx = ctx.createConfigurationContext(cfg)
            val wall = android.widget.LinearLayout(ctx).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setBackgroundColor(if (night) 0xFF10151D.toInt() else 0xFF7C93B5.toInt())
                setPaddingRelative(dp(12), dp(12), dp(12), dp(4))
            }
            AncWidgetProvider.previews(ctx).forEachIndexed { i, (rv, size) ->
                if ((i >= 6) != offline) return@forEachIndexed
                wall.addView(android.widget.TextView(ctx).apply {
                    text = names.getOrElse(i) { "" }
                    textDirection = android.view.View.TEXT_DIRECTION_LTR
                    textSize = 11f
                    setTextColor(0xCCFFFFFF.toInt())
                })
                val inner = android.widget.FrameLayout(tctx)
                wall.addView(inner, android.widget.LinearLayout.LayoutParams((size.width * d).toInt(), (size.height * d).toInt()).apply {
                    topMargin = dp(2); bottomMargin = dp(10)
                })
                inner.addView(rv.apply(tctx, inner))
            }
            custom(wall)
        }
        heading("בהיר")
        show(false)
        heading("כהה")
        show(true)
    }

    fun allSettings() = Screen("כל הגדרות המכשיר", onShow = { it.exec(AncController.Action.LoadSettings) }) { st ->
        val set = st.settings
        val linked = st.link == LinkState.CONNECTED || st.link == LinkState.CONNECTING
        if (S.LOADED !in set) {
            if (linked) loading("טוען את ההגדרות מהאוזניות…")
            else {
                note("כדי לראות ולשנות הגדרות, האוזניות צריכות להיות מחוברות לטלפון.", top = 20)
                button("התחברות לאוזניות") { host.exec(AncController.Action.LoadSettings) }
            }
        }

        section("sound", R.drawable.ic_sec_sound, "איכות צליל / עוצמה") {
            if (st.bgmSupported) row("מצב האזנה", if (st.bgmOn) "מוזיקת רקע" else "רגיל") { host.push(listening()) }
            if (st.eqSupported) row("אקולייזר", ctx.getString((EqPresets.byCode(st.eqPreset) ?: EqPresets.all[0]).name)) { host.openEqualizer() }
            if (st.eqSupported) row("מצא את האקולייזר שלך") { host.push(findEq()) }
            set[S.DSEE]?.let { row("DSEE Extreme", if (it == 0x01) "אוטומטי" else "כבוי") { host.push(dsee()) } }
        }
        if (st.supportsAutoAmbient || st.stcSupported || S.STC in set) {
            section("ambient", R.drawable.ic_mode_ambient, "שליטה בקול הסביבה") {
                if (st.supportsAutoAmbient) row("קול סביבתי אוטומטי",
                    if (st.autoAmbient) "פועל · רגישות ${sensName(st.autoAmbientSensitivity)}" else "כבוי") { host.push(autoAmbient()) }
                if (st.stcSupported || S.STC in set) row("דיבור לשיחה (Speak-to-Chat)", stcSummary(set)) { host.push(speakToChat()) }
            }
        }
        section("adaptive", R.drawable.ic_sec_adaptive, "שליטה אדפטיבית") {
            row("שליטה אדפטיבית בקול", if (Adaptive.isEnabled(ctx)) "פועל" else "כבוי") { host.push(adaptive()) }
        }
        section("connection", R.drawable.ic_sec_connection, "חיבור") {
            row("מכשירים מחוברים") { host.push(devices()) }
            set[S.CONN_PRIOR]?.let {
                row("איכות חיבור Bluetooth", if (it == 0x00) "עדיפות לאיכות צליל" else "עדיפות לחיבור יציב") { host.push(connection()) }
            }
            set[S.SRC_SWITCH]?.let { row("מעבר בין מכשירי ניגון", if (it == 1) "פועל" else "כבוי") { host.push(sourceSwitch()) } }
        }
        section("controls", R.drawable.ic_sec_controls, "שליטה") {
            if (set[S.TOUCH_L] != null) row("פונקציית חיישן המגע",
                "שמאל: ${touchName(set[S.TOUCH_L])}\nימין: ${touchName(set[S.TOUCH_R])}") { host.push(touch()) }
            set[S.NC_TOGGLE]?.let { row("החלפת מצבי קול הסביבה", ncToggleText(it)) { host.push(ncToggle()) } }
            gsRows(st, "controls")
            set[S.HEAD_GESTURE]?.let {
                row("תנועות ראש", onOffText(it)) { host.push(headGesture()) }
                row("בדיקת תנועות ראש (ניסיוני)") { host.push(gestureTest()) }
            }
            set[S.AUTO_PAUSE]?.let { row("עצירה כשמוציאים את האוזניות", onOffText(it)) { host.push(autoPause()) } }
        }
        section("voice", R.drawable.ic_sec_voice, "עוזר קולי") {
            set[S.VOICE_ASSIST]?.let { row("עוזר קולי", voiceAssistText(it)) { host.push(voiceAssist()) } }
                ?: note("לא זמין.", top = 0)
        }
        section("wearing", R.drawable.ic_sec_wearing, "התאמה לאוזן") {
            row("בדיקת התאמת האטמים", "בודקת שהאטמים אוטמים היטב את האוזן") { host.push(fitTest()) }
        }
        section("battery", R.drawable.ic_sec_battery, "סוללה") {
            set[S.BATTERY_SAFE]?.let { row("חיסכון אוטומטי בסוללה", onOffText(it)) { host.push(batterySafe()) } }
            set[S.CARING_CHARGE]?.let { row("הגנה על הסוללה", onOffText(it)) { host.push(caringCharge()) } }
            set[S.AUTO_OFF]?.let { row("כיבוי אוטומטי", autoOffText(it)) { host.push(autoOff()) } }
        }
        section("calling", R.drawable.ic_sec_call, "שיחות") {
            val viaGs = gsRows(st, "calling")
            val legacy = set[S.SELF_VOICE]?.let { row("שמיעת הקול שלך בשיחה", onOffText(it)) { host.push(selfVoice()) } }
            if (viaGs == 0 && legacy == null) note(if (S.LOADED in set) "האוזניות לא מדווחות על הגדרות שיחה." else "לא נטען עדיין.", top = 0)
        }
        section("system", R.drawable.ic_sec_system, "מערכת") {
            row("גרסת WF-1000XM6", st.fwVersion ?: "—")
            gsRows(st, "system")
            set[S.VG_ON]?.let {
                val vol = set[S.VG_VOL]
                row("התראות והנחיה קולית", onOffText(it) + (if (vol != null) " · עוצמה ${signed(vol)}" else "")) { host.push(voiceGuide()) }
            }
        }
    }

    // ------------------------------------------------------------------ Ambient sound

    val sensNames = listOf("רגילה", "גבוהה", "נמוכה")
    fun sensName(v: Int) = sensNames.getOrElse(v) { sensNames[0] }

    private val stcSensNames = listOf("אוטומטית", "גבוהה", "נמוכה")
    private val stcTimeNames = listOf("אחרי כ־5 שניות", "אחרי כ־15 שניות", "אחרי כ־30 שניות", "לא לחזור לבד")

    fun stcSummary(set: Map<String, Int>): String {
        val on = set[S.STC] ?: return "—"
        if (!S.isOn(on)) return "כבוי"
        val time = set[S.STC_TIME]?.let { stcTimeNames.getOrNull(it) }
        return "פועל" + (time?.let { " · חזרה $it" } ?: "")
    }

    fun autoAmbient() = Screen("קול סביבתי אוטומטי") { st ->
        toggleBox("קול סביבתי אוטומטי", st.autoAmbient) {
            host.exec(AncController.Action.SetAmbient(null, null, it))
        }
        paragraph("במצב קול הסביבה, האוזניות מודדות את הרעש שמסביבך ומכוונות לבד כמה מהסביבה ייכנס לאוזן. במקום שקט נשמע יותר מהסביבה, ובמקום רועש פחות.")
        if (st.autoAmbient) {
            heading("רגישות לשינויי רעש")
            radio("רגילה", "מתאימה לרוב המקומות.", st.autoAmbientSensitivity == 0) {
                host.exec(AncController.Action.SetAmbient(null, null, null, 0))
            }
            radio("גבוהה", "מגיבה מהר גם לשינויים קטנים ברעש.", st.autoAmbientSensitivity == 1) {
                host.exec(AncController.Action.SetAmbient(null, null, null, 1))
            }
            radio("נמוכה", "משתנה רק כשהרעש משתנה הרבה, כך שהצליל יציב יותר.", st.autoAmbientSensitivity == 2) {
                host.exec(AncController.Action.SetAmbient(null, null, null, 2))
            }
        }
        note("כשההגדרה פועלת, אי אפשר לשנות ידנית את עוצמת קול הסביבה.")
    }

    fun speakToChat() = Screen("דיבור לשיחה") { st ->
        val set = st.settings
        val on = S.isOn(set[S.STC])
        toggleBox("דיבור לשיחה (Speak-to-Chat)", on) {
            host.exec(AncController.Action.SetSetting(S.STC, S.onOff(it)))
        }
        paragraph("כשמתחילים לדבר, האוזניות מזהות את הקול שלך, עוצרות את הניגון ופותחות את קול הסביבה, כדי שתשמע את מי שמולך בלי להוציא אותן. כשהשיחה נגמרת, הן חוזרות לבד למה שהיה קודם.")
        if (S.STC !in set) {
            note("המצב הנוכחי עוד לא נקרא מהאוזניות.")
            return@Screen
        }
        heading("רגישות לזיהוי דיבור")
        val sens = set[S.STC_SENS]
        radio("אוטומטית", "האוזניות מתאימות את הרגישות לרעש שסביבך.", sens == 0) {
            host.exec(AncController.Action.SetSetting(S.STC_SENS, 0))
        }
        radio("גבוהה", "מזהה גם דיבור שקט.", sens == 1) { host.exec(AncController.Action.SetSetting(S.STC_SENS, 1)) }
        radio("נמוכה", "מגיבה רק לדיבור ברור, כך שפחות קורה שהתכונה נדלקת בטעות.", sens == 2) {
            host.exec(AncController.Action.SetSetting(S.STC_SENS, 2))
        }
        heading("חזרה למצב הקודם")
        val time = set[S.STC_TIME]
        stcTimeNames.forEachIndexed { i, name ->
            val desc = if (i == 3) "חוזרים בנגיעה בחיישן המגע." else null
            radio(name, desc, time == i) { host.exec(AncController.Action.SetSetting(S.STC_TIME, i)) }
        }
        note("גם שיעול או זמזום יכולים להפעיל את התכונה. בשיחת טלפון היא לא פועלת.")
    }

    // ------------------------------------------------------------------ Home screen

    private fun homeCardTitle(key: String) = when (key) {
        HomeCards.ANC -> "שליטה בקול הסביבה"
        HomeCards.EQ -> "אקולייזר"
        HomeCards.LISTENING -> "מצב האזנה"
        HomeCards.STC -> "דיבור לשיחה (Speak-to-Chat)"
        HomeCards.ADAPTIVE -> "שליטה אדפטיבית בקול"
        else -> key
    }

    fun editHome() = Screen("עריכת מסך הבית") { st ->
        toggleBox("אנימציה בפתיחה", IntroAnimation.enabled(ctx)) { IntroAnimation.setEnabled(ctx, it); host.refresh() }
        note("כשהאפליקציה נפתחת או כשהאוזניות מתחברות, הקופסה נפתחת והאוזניות יוצאות ממנה למקומן. נגיעה במסך מדלגת על האנימציה.")
        heading("קיצורי דרך")
        paragraph("סמן אילו קיצורי דרך יופיעו במסך הבית, ושנה את הסדר שלהם בעזרת החצים.")
        spacer(6)
        val order = HomeCards.order(ctx)
        val hidden = HomeCards.hidden(ctx)
        order.forEachIndexed { i, key ->
            val available = when (key) {
                HomeCards.EQ -> st.eqSupported
                HomeCards.LISTENING -> st.bgmSupported
                HomeCards.STC -> st.stcSupported || S.STC in st.settings
                else -> true
            }
            orderRow(
                homeCardTitle(key), if (available) null else "האוזניות לא מדווחות על התכונה הזו",
                key !in hidden, i > 0, i < order.size - 1,
                onCheck = { HomeCards.toggle(ctx, key); host.refresh() },
                onUp = { HomeCards.move(ctx, key, -1); host.refresh() },
                onDown = { HomeCards.move(ctx, key, 1); host.refresh() },
            )
        }
        spacer(10)
        outlineButton("החזרה לברירת המחדל") { HomeCards.reset(ctx); host.refresh() }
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
        val red = touchSide == 1
        tabs(listOf("שמאל" to 0, "ימין" to 1), touchSide) { touchSide = it; host.refresh() }
        val side = if (touchSide == 0) "השמאלית" else "הימנית"
        val caps = Touch.keys(st).firstOrNull { it.key == touchSide }

        if (caps == null) {
            // The earbuds did not describe their options: offer the common sets
            paragraph("בחר מה יקרה כשנוגעים בחיישן המגע של האוזנייה $side.")
            heading("פונקציה")
            for ((code, name) in touchPresets) {
                if (code == 0x10 && cur != 0x10) continue
                radio(name, null, cur == code) { host.exec(AncController.Action.SetSetting(key, code)) }
            }
            heading("אופן ההפעלה")
            when (cur) {
                0x35 -> {
                    gesture(R.drawable.ic_tap1, "נגיעה", "מעבר בין ביטול רעשים לקול סביבתי")
                    gesture(R.drawable.ic_hold, "נגיעה ממושכת", Touch.functionName(0x10))
                }
                0x20 -> {
                    gesture(R.drawable.ic_tap1, "נגיעה", "ניגון / השהיה", red = red)
                    gesture(R.drawable.ic_tap2, "נגיעה כפולה", "השיר הבא", red = red)
                    gesture(R.drawable.ic_tap3, "שלוש נגיעות", "השיר הקודם", red = red)
                    gesture(R.drawable.ic_hold, "נגיעה ממושכת", "הפעלת העוזר הקולי", red = red)
                }
                0xFF -> note("לא תתבצע פעולה בנגיעה בחיישן.", top = 0)
                else -> note("כדי לראות את כל האפשרויות, פתח את המסך כשהאוזניות מחוברות.", top = 0)
            }
            return@Screen
        }

        paragraph("בחר מה יקרה כשנוגעים בחיישן המגע של האוזנייה $side. אפשר גם להגדיר בעצמך מה תעשה כל תנועה.")
        heading("פונקציה")
        for (p in caps.presets) {
            radio(Touch.presetName(p.preset), presetHint(p), cur == p.preset) {
                host.exec(AncController.Action.SetSetting(key, p.preset))
            }
        }
        if (cur != null && caps.presets.none { it.preset == cur }) radio(Touch.presetName(cur), null, true) {}

        val preset = caps.presets.firstOrNull { it.preset == cur }
        if (preset != null && preset.preset != Touch.PRESET_NONE) {
            val repeat = preset.actions.filter { it.action == Touch.REPEAT_TAP }
            val fixed = preset.actions.filter { it.action != Touch.REPEAT_TAP }
            heading(if (preset.isCustom) "אופן ההפעלה – הקש על תנועה כדי לשנות אותה" else "אופן ההפעלה")
            for (c in preset.custom) {
                val f = Touch.customFunction(st, preset.preset, c)
                row(Touch.actionName(c.action), Touch.functionName(f)) {
                    val options = c.options.ifEmpty { listOf(c.default) }
                    host.choose(Touch.actionName(c.action), options.map { Touch.functionName(it) }, options.indexOf(f)) { pick ->
                        val chosen = options[pick]
                        val acts = preset.custom.map { cc ->
                            Touch.Act(cc.action, if (cc.action == c.action) chosen else Touch.customFunction(st, preset.preset, cc))
                        }
                        host.exec(AncController.Action.SetTouchCustom(preset.preset, acts))
                    }
                }
            }
            for (a in fixed) gesture(Touch.actionIcon(a.action), Touch.actionName(a.action), Touch.functionName(a.function), red = red)
            val usesQuickAccess = fixed.any { it.function == 0x43 || it.function == 0x44 } ||
                preset.custom.any { Touch.customFunction(st, preset.preset, it).let { f -> f == 0x43 || f == 0x44 } }
            if (usesQuickAccess) note("\"גישה מהירה\" פותחת שירות שנבחר מראש בטלפון. בחירת השירות עצמו לא זמינה כאן.")
            // Which modes a tap switches between is set on its own screen
            val tapFn = (preset.custom.firstOrNull { it.action == Touch.TAP }?.let { Touch.customFunction(st, preset.preset, it) })
                ?: fixed.firstOrNull { it.action == Touch.TAP }?.function
            if (tapFn != null && Touch.switchesModes(tapFn) && st.settings[S.NC_TOGGLE] != null) {
                row("המצבים שמתחלפים בנגיעה", ncToggleText(st.settings[S.NC_TOGGLE])) { host.push(ncToggle()) }
            }
            if (repeat.isNotEmpty()) {
                heading("שליטה בעוצמה")
                note("נגיעות מהירות ברצף משנות את עוצמת הקול. בחלק מהמקרים זה לא פועל, למשל בזמן שיחה.", top = 0)
                for (a in repeat) gesture(Touch.actionIcon(a.action), Touch.actionName(a.action), Touch.functionName(a.function), red = red)
            }
        } else if (cur == Touch.PRESET_NONE) {
            note("נגיעה בחיישן של האוזנייה $side לא תבצע שום פעולה.")
        }
        spacer(8)
        outlineButton("החזרה לברירת המחדל") { host.exec(AncController.Action.SetSetting(key, caps.defaultPreset)) }
    }

    /** One-line summary of a set: what a tap does, or "you choose" for custom sets. */
    private fun presetHint(p: Touch.Preset): String? = when {
        p.preset == Touch.PRESET_NONE -> null
        p.isCustom -> "בוחרים בעצמך מה עושה כל תנועה"
        else -> p.actions.firstOrNull { it.action == Touch.TAP }?.let { "נגיעה: " + Touch.functionName(it.function) }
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
        link("בדיקת תנועות ראש (ניסיוני)") { host.push(gestureTest()) }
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
        paragraph("• אקולייזר\n• DSEE Extreme\n• דיבור לשיחה (Speak-to-Chat)\n• שליטה קולית ועוזר קולי", top = 6)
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

    // ================================================================== Stage 2

    // ------------------------------------------------------------------ Adaptive sound control

    private fun choiceText(ctx: android.content.Context, a: Adaptive.Activity): String {
        val m = Adaptive.mode(ctx, a)
        return when (m) {
            AncMode.NOISE_CANCELLING -> "ביטול רעשים"
            AncMode.AMBIENT -> "קול סביבתי ${Adaptive.level(ctx, a)}"
            else -> "כבוי"
        }
    }

    fun adaptive() = Screen("שליטה אדפטיבית בקול") { _ ->
        val on = Adaptive.isEnabled(ctx)
        paragraph("האפליקציה מזהה אם אתה במקום, בהליכה, בריצה או בנסיעה, ומחליפה לבד את מצב השליטה בקול הסביבה לפי מה שבחרת לכל פעילות.", top = 8)
        toggleBox("התאמה אוטומטית לפי פעילות", on) { v ->
            if (v && !Adaptive.hasPermission(ctx)) {
                host.requestActivityPermission { Adaptive.setEnabled(ctx, true); host.refresh() }
            } else {
                Adaptive.setEnabled(ctx, v)
                host.refresh()
            }
        }
        if (on) {
            val cur = Adaptive.current(ctx)
            note(if (cur != null) "פעילות נוכחית: ${cur.title}" else "ממתין לזיהוי הפעילות הראשונה…")
        }
        heading("הגדרה לכל פעילות")
        for (a in Adaptive.Activity.entries) row(a.title, choiceText(ctx, a)) { host.push(activity(a)) }
        divider(top = 6)
        note("הזיהוי נעשה בטלפון באמצעות שירותי Google, ופועל רק כשהאוזניות מחוברות. שינוי ידני של המצב נשאר בתוקף עד שהפעילות מתחלפת.")
    }

    private fun activity(a: Adaptive.Activity) = Screen(a.title) { _ ->
        val ill = when (a) {
            Adaptive.Activity.STAYING -> R.drawable.ill_act_still
            Adaptive.Activity.WALKING -> R.drawable.ill_act_walk
            Adaptive.Activity.RUNNING -> R.drawable.ill_act_run
            Adaptive.Activity.TRAVEL -> R.drawable.ill_act_travel
        }
        image(ill, 150)
        val mode = Adaptive.mode(ctx, a)
        val level = Adaptive.level(ctx, a)
        val modes = listOf(AncMode.NOISE_CANCELLING, AncMode.AMBIENT, AncMode.OFF)
        segments(listOf("ביטול רעשים", "קול סביבתי", "כבוי"), modes.indexOf(mode).coerceAtLeast(0)) { i ->
            Adaptive.setChoice(ctx, a, modes[i], level); host.refresh()
        }
        when (mode) {
            AncMode.NOISE_CANCELLING -> note("מפחית את רעשי הסביבה, להאזנה שקטה ומרוכזת.")
            AncMode.AMBIENT -> {
                note("משמיע את הסביבה יחד עם המוזיקה, כדי שתשמע מה קורה סביבך.")
                heading("עוצמת קול סביבתי: $level")
                slider(1, 20, level) { Adaptive.setChoice(ctx, a, AncMode.AMBIENT, it); host.refresh() }
            }
            else -> note("בלי ביטול רעשים ובלי קול סביבתי.")
        }
        link("איפוס לברירת המחדל") { Adaptive.reset(ctx, a); host.refresh() }
    }

    // ------------------------------------------------------------------ Find your equalizer

    private class Round(val name: String, val bands: IntArray, val a: IntArray, val b: IntArray)
    private val rounds = listOf(
        Round("בס", intArrayOf(0, 1, 2), intArrayOf(4, 4, 3), intArrayOf(-1, -1, 0)),
        Round("צלילים נמוכים־אמצעיים", intArrayOf(3, 4), intArrayOf(2, 2), intArrayOf(-2, -2)),
        Round("קולות ודיבור", intArrayOf(5, 6), intArrayOf(3, 2), intArrayOf(-1, -1)),
        Round("צלילים גבוהים", intArrayOf(7, 8, 9), intArrayOf(2, 3, 4), intArrayOf(-1, -2, -2)),
    )
    private var findStep = 0
    private val picks = IntArray(4)

    private fun findBands(upTo: Int): List<Int> {
        val out = IntArray(10)
        for (r in 0..upTo.coerceAtMost(rounds.size - 1)) {
            val rd = rounds[r]
            val vals = if (picks[r] == 0) rd.a else rd.b
            rd.bands.forEachIndexed { i, band -> out[band] = vals[i] }
        }
        return out.toList()
    }

    private fun applyFind(h: Host, upTo: Int) =
        h.exec(AncController.Action.SetEqBands(0xA2, findBands(upTo)))

    fun findEq() = Screen("מצא את האקולייזר שלך", onShow = { findStep = 0; picks.fill(0) }) { _ ->
        when {
            findStep == 0 -> {
                image(R.drawable.ill_find_eq, 150)
                title("מצא את איזון הצליל שאתה אוהב")
                paragraph("הפעל מוזיקה שאתה מכיר. בכל שלב תשווה בין שתי אפשרויות ותבחר את זו שנשמעת לך טוב יותר.")
                note("התוצאה תישמר ב\"מותאם 2\" באקולייזר.")
                button("התחלה") { findStep = 1; applyFind(host, 0); host.refresh() }
            }
            findStep <= rounds.size -> {
                val r = findStep - 1
                title("שלב $findStep מתוך ${rounds.size}: ${rounds[r].name}")
                paragraph("הקש על א׳ ועל ב׳ כדי לשמוע את ההבדל בזמן שהמוזיקה מתנגנת, ובחר את מה שאתה מעדיף.")
                segments(listOf("א׳", "ב׳"), picks[r]) { i -> picks[r] = i; applyFind(host, r); host.refresh() }
                chart(findBands(r))
                button(if (findStep == rounds.size) "סיום" else "הבא") {
                    findStep++
                    if (findStep <= rounds.size) { picks[findStep - 1] = 0; applyFind(host, findStep - 1) }
                    host.refresh()
                }
            }
            else -> {
                title("האיזון שלך נשמר")
                chart(findBands(rounds.size - 1))
                paragraph("ההגדרה נשמרה ב\"מותאם 2\" ופעילה עכשיו. אפשר לכוונן אותה בכל עת במסך האקולייזר.")
                button("פתיחת האקולייזר") { host.openEqualizer() }
                outlineButton("התחלה מחדש") { findStep = 0; picks.fill(0); host.refresh() }
            }
        }
    }

    // ------------------------------------------------------------------ Ear tip fit test

    fun fitTest() = Screen("בדיקת התאמת האטמים", onShow = { AncController.resetFitIfIdle(it.ctx) }) { st ->
        val state = st.settings[S.FIT_STATE] ?: 0
        image(R.drawable.ill_fit, 130)
        when (state) {
            1 -> {
                title("מודד…")
                paragraph("יישמע צליל קצר באוזניות. אל תזוז ואל תיגע באוזניות עד סוף המדידה.")
                spinner()
                outlineButton("ביטול") { host.exec(AncController.Action.FitCancel) }
            }
            2 -> {
                title("המדידה הסתיימה")
                val l = st.settings[S.FIT_L]
                val r = st.settings[S.FIT_R]
                fun line(badge: String, v: Int?) = result(badge, v == 0,
                    if (v == 0) "האטם אוטם היטב" else "האטם לא אוטם מספיק",
                    if (v == 0) "אין צורך לשנות דבר." else "נסה להכניס את האוזנייה עמוק יותר ולסובב אותה מעט, או להחליף לאטם בגודל אחר.")
                line("L", l)
                line("R", r)
                button("מדידה חוזרת") { host.exec(AncController.Action.FitTest) }
                outlineButton("סיום") { host.pop() }
            }
            3 -> {
                title("המדידה לא הושלמה")
                paragraph(when (st.settings[S.FIT_ERR]) {
                    0x01 -> "אין חיבור לאוזנייה השמאלית."
                    0x02 -> "אין חיבור לאוזנייה הימנית."
                    0x03 -> "הבדיקה לא זמינה כרגע. נסה שוב בעוד רגע."
                    0x04 -> "נראה שהאוזנייה השמאלית לא באוזן."
                    0x05 -> "נראה שהאוזנייה הימנית לא באוזן."
                    0x06 -> "נראה ששתי האוזניות לא באוזניים."
                    0x10 -> "אין חיבור לאוזניות. ודא שהן מחוברות לטלפון ונסה שוב."
                    else -> "המדידה נכשלה. נסה שוב במקום שקט, בלי לזוז."
                })
                button("ניסיון חוזר") { host.exec(AncController.Action.FitTest) }
            }
            else -> {
                title("כמה טוב האטמים אוטמים?")
                paragraph("הבדיקה מודדת את האטימה של כל אוזנייה. אטימה טובה משפרת את ביטול הרעשים ואת הבס.")
                paragraph("• הכנס את שתי האוזניות היטב לאוזניים\n• עמוד במקום שקט ואל תזוז\n• אל תיגע באוזניות בזמן המדידה", top = 8)
                button("התחלת מדידה") { host.exec(AncController.Action.FitTest) }
            }
        }
    }

    // ------------------------------------------------------------------ Connected devices

    fun devices() = Screen("מכשירים מחוברים", onShow = { it.exec(AncController.Action.LoadDevices) }) { st ->
        paragraph("האוזניות יכולות להיות מחוברות לשני מכשירים בו־זמנית. הקש על מכשיר כדי לחבר, לנתק או להסיר אותו.", top = 8)
        val list = st.devices
        if (list == null) { loading("טוען את רשימת המכשירים…"); return@Screen }
        if (list.isEmpty() && st.link == LinkState.ERROR) {
            note(st.lastError ?: "אין חיבור לאוזניות.")
            button("ניסיון חוזר") { host.exec(AncController.Action.LoadDevices) }
            return@Screen
        }
        val connected = list.filter { it.connected }
        val paired = list.filter { !it.connected }
        heading("מחוברים")
        if (connected.isEmpty()) note("אין מכשירים מחוברים.", top = 0)
        for (d in connected) row(d.name.ifEmpty { d.mac }, if (d.playback) "מנגן כעת" else "מחובר") {
            host.choose(d.name, listOf("ניתוק", "הסרת צימוד")) { i ->
                if (i == 0) host.exec(AncController.Action.DeviceOp(d.mac, 0))
                else host.confirm("להסיר את ${d.name}?", "המכשיר יוסר מרשימת המכשירים של האוזניות. כדי לחבר אותו שוב יהיה צורך בצימוד מחדש.", "הסרה") {
                    host.exec(AncController.Action.DeviceOp(d.mac, 2))
                }
            }
        }
        heading("מצומדים")
        if (paired.isEmpty()) note("אין מכשירים נוספים.", top = 0)
        for (d in paired) row(d.name.ifEmpty { d.mac }, "לא מחובר") {
            host.choose(d.name, listOf("חיבור", "הסרת צימוד")) { i ->
                if (i == 0) host.exec(AncController.Action.DeviceOp(d.mac, 1))
                else host.confirm("להסיר את ${d.name}?", "המכשיר יוסר מרשימת המכשירים של האוזניות. כדי לחבר אותו שוב יהיה צורך בצימוד מחדש.", "הסרה") {
                    host.exec(AncController.Action.DeviceOp(d.mac, 2))
                }
            }
        }
        divider(top = 8)
        row("חיבור מכשיר חדש") {
            host.confirm("חיבור מכשיר חדש", "האוזניות יעברו למצב צימוד. אחר כך חפש אותן בהגדרות ה־Bluetooth של המכשיר החדש.", "המשך") {
                host.exec(AncController.Action.PairingMode)
                host.toast("האוזניות במצב צימוד")
            }
        }
        st.settings[S.SRC_SWITCH]?.let { row("מעבר בין מכשירי ניגון", if (it == 1) "פועל" else "כבוי") { host.push(sourceSwitch()) } }
    }

    // ------------------------------------------------------------------ Head gesture test (experimental)

    private class GestureEvent(val type: Int, val at: Long)
    private val gestureEvents = ArrayList<GestureEvent>()
    private var gestureHost: Host? = null
    private val gestureListener: (Int) -> Unit = { g ->
        gestureEvents.add(0, GestureEvent(g, System.currentTimeMillis()))
        while (gestureEvents.size > 12) gestureEvents.removeAt(gestureEvents.size - 1)
        gestureHost?.refresh()
    }

    fun gestureTest() = Screen(
        "בדיקת תנועות ראש",
        onShow = { h ->
            gestureHost = h
            AncController.addGestureListener(gestureListener)
            h.exec(AncController.Action.GestureTraining(true))
        },
        onHide = { h ->
            AncController.removeGestureListener(gestureListener)
            gestureHost = null
            h.exec(AncController.Action.GestureTraining(false))
        },
    ) { st ->
        paragraph("הבדיקה מכניסה את האוזניות למצב תרגול, שבו הן מדווחות לטלפון על כל תנועת ראש שהן מזהות. כך נבדוק אם אפשר לחבר לתנועות פעולות נוספות.", top = 8)
        val active = st.settings[S.GESTURE_TRAINING] == 0x00
        val linked = st.link == LinkState.CONNECTED
        note(when {
            !linked -> "מתחבר לאוזניות…"
            active -> "מצב תרגול פעיל. הנהן או נער את הראש."
            else -> "ממתין לאישור מהאוזניות… אם זה לא משתנה, נסה לצאת ולהיכנס שוב."
        })
        if (!S.isOn(st.settings[S.HEAD_GESTURE])) note("שים לב: \"תנועות ראש\" כבויות בהגדרות. ייתכן שצריך להפעיל אותן כדי שהזיהוי יעבוד.")

        val nods = gestureEvents.count { it.type == 0 }
        val shakes = gestureEvents.count { it.type == 1 }
        heading("זוהו")
        result("✓", true, "הנהונים: $nods", "תנועת ראש למעלה ולמטה")
        result("✓", true, "ניעורים: $shakes", "תנועת ראש לצדדים")

        heading("אחרונים")
        if (gestureEvents.isEmpty()) note("עדיין לא זוהתה תנועה.", top = 0)
        val now = System.currentTimeMillis()
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
        for (e in gestureEvents) {
            val ago = ((now - e.at) / 1000).coerceAtLeast(0)
            row((if (e.type == 0) "הנהון" else "ניעור ראש") + "  ·  " + fmt.format(java.util.Date(e.at)),
                if (ago < 60) "לפני $ago שניות" else null)
        }
        divider(top = 8)
        note("כדאי לנסות גם כשמוזיקה מתנגנת, וגם אחרי כמה דקות. כך נדע אם מצב התרגול נשאר פעיל לאורך זמן.")
        outlineButton("איפוס הספירה") { gestureEvents.clear(); host.refresh() }
    }
}
