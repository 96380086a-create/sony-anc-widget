package com.ancwidget.sony

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home-screen widget in five sizes. Android picks the layout that best fits the space the user gives it:
 * 1x1 round button · a mode bar (2x1 to 4x1) · a 2x2 list · 4x2 with battery · 4x3 with ambient level and Speak-to-Chat.
 * Follows the phone's light / dark theme.
 */
class AncWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        AncController.init(ctx)
        for (id in ids) mgr.updateAppWidget(id, build(ctx))
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, newOptions: Bundle?) {
        AncController.init(ctx)
        mgr.updateAppWidget(id, build(ctx))
    }

    companion object {
        private data class Seg(val mode: AncMode, val root: Int, val icon: Int, val label: Int, val req: Int)

        private val SEGS = listOf(
            Seg(AncMode.NOISE_CANCELLING, R.id.seg_nc, R.id.seg_nc_icon, R.id.seg_nc_label, 1),
            Seg(AncMode.AMBIENT, R.id.seg_amb, R.id.seg_amb_icon, R.id.seg_amb_label, 2),
            Seg(AncMode.OFF, R.id.seg_off, R.id.seg_off_icon, R.id.seg_off_label, 3),
        )

        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, AncWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = build(ctx)
            for (id in ids) mgr.updateAppWidget(id, views)
        }

        /** Every size, for the preview page inside the app. */
        fun previews(ctx: Context): List<Pair<RemoteViews, SizeF>> {
            val st = StateStore.get(ctx)
            return listOf(
                single(ctx, st) to SizeF(76f, 76f),
                compact(ctx, st, labels = false) to SizeF(150f, 64f),
                compact(ctx, st, labels = true) to SizeF(300f, 64f),
                square(ctx, st) to SizeF(150f, 150f),
                full(ctx, st) to SizeF(300f, 150f),
                large(ctx, st) to SizeF(300f, 230f),
                offSmall(ctx, st, BtLink.Status.NOT_LINKED) to SizeF(76f, 76f),
                offBar(ctx, st, BtLink.Status.NOT_LINKED, wide = true) to SizeF(300f, 64f),
                offFull(ctx, st, BtLink.Status.NOT_LINKED, wide = false) to SizeF(150f, 150f),
                offFull(ctx, st, BtLink.Status.NOT_LINKED, wide = true) to SizeF(300f, 150f),
            )
        }

        /** Why the earbuds can't be controlled right now, or null when they are connected (or it can't be told). */
        private fun offline(ctx: Context, st: HeadphoneState): BtLink.Status? {
            if (st.link == LinkState.CONNECTED) return null
            return when (val s = BtLink.status(ctx)) {
                BtLink.Status.LINKED, BtLink.Status.UNKNOWN -> null
                else -> s
            }
        }

        private fun build(ctx: Context): RemoteViews {
            val st = StateStore.get(ctx)
            val off = offline(ctx, st)
            return if (Build.VERSION.SDK_INT >= 31) {
                RemoteViews(
                    if (off != null) mapOf(
                        SizeF(40f, 40f) to offSmall(ctx, st, off),
                        SizeF(110f, 40f) to offBar(ctx, st, off, wide = false),
                        SizeF(200f, 40f) to offBar(ctx, st, off, wide = true),
                        SizeF(110f, 110f) to offFull(ctx, st, off, wide = false),
                        SizeF(180f, 120f) to offFull(ctx, st, off, wide = true),
                    ) else mapOf(
                        SizeF(40f, 40f) to single(ctx, st),
                        SizeF(110f, 40f) to compact(ctx, st, labels = false),
                        SizeF(200f, 40f) to compact(ctx, st, labels = true),
                        SizeF(110f, 110f) to square(ctx, st),
                        SizeF(180f, 120f) to full(ctx, st),
                        SizeF(250f, 195f) to large(ctx, st),
                    )
                )
            } else {
                if (off != null) offFull(ctx, st, off, wide = true) else full(ctx, st)
            }
        }

        // ------------------------------------------------------------ not connected

        private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 20, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun openBluetooth(ctx: Context): PendingIntent = PendingIntent.getActivity(
            ctx, 21, Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** "Connect": try to reach the earbuds; with Bluetooth off or no earbuds paired, open the Bluetooth settings. */
        private fun connectAction(ctx: Context, off: BtLink.Status): PendingIntent =
            if (off == BtLink.Status.BT_OFF || off == BtLink.Status.NO_DEVICE) openBluetooth(ctx)
            else servicePi(ctx, ControlService.ACTION_REFRESH, 11)

        private fun offTitle(ctx: Context, off: BtLink.Status) = ctx.getString(
            when (off) {
                BtLink.Status.BT_OFF -> R.string.w_off_bt_off
                BtLink.Status.NO_DEVICE -> R.string.w_off_no_device
                else -> R.string.w_off_title
            }
        )

        private fun offSub(ctx: Context, st: HeadphoneState, off: BtLink.Status): String = when {
            st.link == LinkState.CONNECTING || st.pendingMode != null -> ctx.getString(R.string.status_connecting)
            off == BtLink.Status.NOT_LINKED && st.link == LinkState.ERROR -> ctx.getString(R.string.w_off_failed)
            off == BtLink.Status.NOT_LINKED -> ctx.getString(R.string.w_off_sub)
            else -> ""
        }

        private fun offSmall(ctx: Context, st: HeadphoneState, off: BtLink.Status): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_off_small)
            v.setTextViewText(R.id.w_off_title,
                if (off == BtLink.Status.BT_OFF) ctx.getString(R.string.w_off_bt) else ctx.getString(R.string.w_off_short))
            v.setOnClickPendingIntent(android.R.id.background, openApp(ctx))
            return v
        }

        private fun offBar(ctx: Context, st: HeadphoneState, off: BtLink.Status, wide: Boolean): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_off_bar)
            // short texts: the bar is only one row high
            v.setTextViewText(R.id.w_off_title,
                if (off == BtLink.Status.NOT_LINKED) ctx.getString(R.string.w_off_short) else offTitle(ctx, off))
            val sub = offSub(ctx, st, off).let { if (it == ctx.getString(R.string.w_off_sub)) ctx.getString(R.string.w_off_sub_short) else it }
            v.setTextViewText(R.id.w_off_sub, sub)
            v.setViewVisibility(R.id.w_off_sub, if (wide && sub.isNotEmpty()) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.w_off_photo, if (wide) View.VISIBLE else View.GONE)
            v.setViewVisibility(R.id.w_off_connect, if (wide) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(android.R.id.background, openApp(ctx))
            v.setOnClickPendingIntent(R.id.w_off_connect, connectAction(ctx, off))
            return v
        }

        private fun offFull(ctx: Context, st: HeadphoneState, off: BtLink.Status, wide: Boolean): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_off_full)
            v.setTextViewText(R.id.w_off_title, offTitle(ctx, off))
            // the square size has no room for the photo: text and button only, with the short hint
            v.setViewVisibility(R.id.w_off_photo, if (wide) View.VISIBLE else View.GONE)
            val sub = offSub(ctx, st, off).let {
                if (!wide && it == ctx.getString(R.string.w_off_sub)) ctx.getString(R.string.w_off_sub_short) else it
            }
            v.setTextViewText(R.id.w_off_sub, sub)
            v.setViewVisibility(R.id.w_off_sub, if (sub.isNotEmpty()) View.VISIBLE else View.GONE)
            // the second button (Bluetooth settings) only when there is room, and not twice the same thing
            val btOnly = off == BtLink.Status.BT_OFF || off == BtLink.Status.NO_DEVICE
            v.setViewVisibility(R.id.w_off_bt, if (wide && !btOnly) View.VISIBLE else View.GONE)
            v.setTextViewText(R.id.w_off_connect,
                if (btOnly) ctx.getString(R.string.w_off_bt) else ctx.getString(R.string.w_off_connect))
            v.setOnClickPendingIntent(android.R.id.background, openApp(ctx))
            v.setOnClickPendingIntent(R.id.w_off_connect, connectAction(ctx, off))
            v.setOnClickPendingIntent(R.id.w_off_bt, openBluetooth(ctx))
            return v
        }

        // ------------------------------------------------------------ layouts

        private fun single(ctx: Context, st: HeadphoneState): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_single)
            val shown = st.pendingMode ?: st.mode
            val icon = when (shown) {
                AncMode.NOISE_CANCELLING -> R.drawable.ic_mode_nc
                AncMode.AMBIENT -> R.drawable.ic_mode_ambient
                AncMode.OFF -> R.drawable.ic_mode_off
                AncMode.UNKNOWN -> R.drawable.ic_earbud_tile
            }
            val active = shown == AncMode.NOISE_CANCELLING || shown == AncMode.AMBIENT
            v.setImageViewResource(R.id.single_icon, icon)
            v.setInt(R.id.single_icon, "setBackgroundResource", if (active) R.drawable.wcircle_on else R.drawable.wcircle_off)
            tint(ctx, v, R.id.single_icon, if (active) R.color.widget_on_accent else R.color.widget_text)
            v.setTextViewText(R.id.single_label, modeShort(ctx, shown))
            v.setOnClickPendingIntent(android.R.id.background, servicePi(ctx, ControlService.ACTION_CYCLE, 10))
            return v
        }

        private fun compact(ctx: Context, st: HeadphoneState, labels: Boolean): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_compact)
            bindSegments(ctx, v, st)
            for (s in SEGS) v.setViewVisibility(s.label, if (labels) View.VISIBLE else View.GONE)
            return v
        }

        private fun square(ctx: Context, st: HeadphoneState): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_square)
            bindSegments(ctx, v, st)
            return v
        }

        private fun full(ctx: Context, st: HeadphoneState): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_full)
            bindHeader(ctx, v, st)
            bindBattery(ctx, v, st, bars = false)
            bindSegments(ctx, v, st)
            return v
        }

        private fun large(ctx: Context, st: HeadphoneState): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_large)
            bindHeader(ctx, v, st)
            bindBattery(ctx, v, st, bars = true)
            bindSegments(ctx, v, st)
            // Ambient sound level: − / + (also switches to ambient sound)
            v.setTextViewText(R.id.w_amb_value, st.ambientLevel.coerceIn(1, 20).toString())
            v.setOnClickPendingIntent(R.id.w_amb_minus, servicePi(ctx, ControlService.ACTION_AMBIENT, 12, delta = -2))
            v.setOnClickPendingIntent(R.id.w_amb_plus, servicePi(ctx, ControlService.ACTION_AMBIENT, 13, delta = 2))
            // Speak-to-Chat toggle, when the earbuds have it
            val stcKnown = st.stcSupported || S.STC in st.settings
            v.setViewVisibility(R.id.w_stc, if (stcKnown) View.VISIBLE else View.GONE)
            v.setImageViewResource(R.id.w_stc_switch, if (S.isOn(st.settings[S.STC])) R.drawable.wswitch_on else R.drawable.wswitch_off)
            v.setOnClickPendingIntent(R.id.w_stc, servicePi(ctx, ControlService.ACTION_STC, 14))
            return v
        }

        // ------------------------------------------------------------ parts

        private fun bindSegments(ctx: Context, v: RemoteViews, st: HeadphoneState) {
            val shown = st.pendingMode ?: st.mode
            for (s in SEGS) {
                val on = s.mode == shown
                v.setInt(s.root, "setBackgroundResource", if (on) R.drawable.wseg_on else R.drawable.wseg_off)
                tint(ctx, v, s.icon, if (on) R.color.widget_on_accent else R.color.widget_text)
                textColor(ctx, v, s.label, if (on) R.color.widget_on_accent else R.color.widget_text)
                v.setOnClickPendingIntent(s.root, servicePi(ctx, ControlService.ACTION_SET, s.req, mode = s.mode))
            }
        }

        private fun bindHeader(ctx: Context, v: RemoteViews, st: HeadphoneState) {
            v.setTextViewText(R.id.w_status, statusLine(ctx, st))
            v.setImageViewResource(R.id.w_dot, when (st.link) {
                LinkState.CONNECTED -> R.drawable.dot_green
                LinkState.CONNECTING -> R.drawable.dot_amber
                LinkState.ERROR -> R.drawable.dot_red
                LinkState.DISCONNECTED -> R.drawable.dot_grey
            })
            val open = PendingIntent.getActivity(
                ctx, 20, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.w_header, open)
            v.setOnClickPendingIntent(R.id.w_refresh, servicePi(ctx, ControlService.ACTION_REFRESH, 11))
        }

        private fun bindBattery(ctx: Context, v: RemoteViews, st: HeadphoneState, bars: Boolean) {
            fun one(text: Int, bar: Int, level: Int, charging: Boolean) {
                v.setTextViewText(text, if (level < 0) "—" else (if (charging) "⚡" else "") + "$level%")
                if (bars) v.setProgressBar(bar, 100, level.coerceAtLeast(0), false)
            }
            one(R.id.w_bat_l, R.id.w_bar_l, st.batteryLeft, st.chargingLeft)
            one(R.id.w_bat_r, R.id.w_bar_r, st.batteryRight, st.chargingRight)
            one(R.id.w_bat_c, R.id.w_bar_c, st.batteryCase, st.chargingCase)
        }

        /** Colours that follow the phone's light / dark theme (Android 12+). */
        private fun tint(ctx: Context, v: RemoteViews, id: Int, color: Int) {
            if (Build.VERSION.SDK_INT >= 31) v.setColorInt(id, "setColorFilter", dayColor(ctx, color), nightColor(ctx, color))
            else v.setInt(id, "setColorFilter", ctx.getColor(color))
        }

        private fun textColor(ctx: Context, v: RemoteViews, id: Int, color: Int) {
            if (Build.VERSION.SDK_INT >= 31) v.setColorInt(id, "setTextColor", dayColor(ctx, color), nightColor(ctx, color))
            else v.setTextColor(id, ctx.getColor(color))
        }

        private fun themed(ctx: Context, night: Boolean): Context {
            val cfg = Configuration(ctx.resources.configuration)
            cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
            return ctx.createConfigurationContext(cfg)
        }

        private fun dayColor(ctx: Context, id: Int) = themed(ctx, false).getColor(id)
        private fun nightColor(ctx: Context, id: Int) = themed(ctx, true).getColor(id)

        private fun servicePi(ctx: Context, action: String, req: Int, mode: AncMode? = null, delta: Int = 0): PendingIntent {
            val i = ControlService.intent(ctx, action, mode).putExtra(ControlService.EXTRA_DELTA, delta)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(ctx, req, i, flags)
            else PendingIntent.getService(ctx, req, i, flags)
        }

        fun modeShort(ctx: Context, m: AncMode): String = ctx.getString(
            when (m) {
                AncMode.NOISE_CANCELLING -> R.string.mode_nc_short
                AncMode.AMBIENT -> R.string.mode_ambient_short
                AncMode.OFF -> R.string.mode_off_short
                AncMode.UNKNOWN -> R.string.mode_unknown_short
            }
        )

        private fun codecName(c: Int): String? = when (c) {
            0x01 -> "SBC"; 0x02 -> "AAC"; 0x10 -> "LDAC"; 0x20 -> "aptX"; 0x21 -> "aptX HD"; 0x30 -> "LC3"
            else -> null
        }

        fun statusLine(ctx: Context, st: HeadphoneState): String = when {
            st.pendingMode != null -> ctx.getString(R.string.w_switching)
            st.link == LinkState.CONNECTING -> ctx.getString(R.string.status_connecting)
            st.link == LinkState.ERROR && st.lastError != null -> st.lastError
            st.link == LinkState.CONNECTED -> ctx.getString(R.string.status_connected) +
                (codecName(st.codec)?.let { " · $it" } ?: "")
            st.updatedAt > 0 -> ctx.getString(R.string.w_updated,
                SimpleDateFormat("HH:mm", Locale.US).format(Date(st.updatedAt)))
            else -> ctx.getString(R.string.w_never)
        }
    }
}
