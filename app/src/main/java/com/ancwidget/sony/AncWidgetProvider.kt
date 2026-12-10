package com.ancwidget.sony

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews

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
        fun updateAll(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, AncWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = build(ctx)
            for (id in ids) mgr.updateAppWidget(id, views)
        }

        /** The three widget sizes, for the in-app preview. */
        fun previews(ctx: Context): List<Pair<RemoteViews, SizeF>> {
            val st = StateStore.get(ctx)
            return listOf(single(ctx, st) to SizeF(72f, 72f), compact(ctx, st) to SizeF(250f, 72f), full(ctx, st) to SizeF(300f, 150f))
        }

        private fun build(ctx: Context): RemoteViews {
            val st = StateStore.get(ctx)
            return if (Build.VERSION.SDK_INT >= 31) {
                RemoteViews(
                    mapOf(
                        SizeF(40f, 40f) to single(ctx, st),
                        SizeF(150f, 40f) to compact(ctx, st),
                        SizeF(200f, 100f) to full(ctx, st),
                    )
                )
            } else {
                full(ctx, st)
            }
        }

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
            v.setInt(R.id.single_icon, "setBackgroundResource", if (active) R.drawable.circle_on else R.drawable.circle_off)
            v.setInt(R.id.single_icon, "setColorFilter", ctx.getColor(if (active) R.color.on_accent else R.color.text_primary))
            v.setTextViewText(R.id.single_label, modeShort(ctx, shown))
            v.setOnClickPendingIntent(R.id.single_root, servicePi(ctx, ControlService.ACTION_CYCLE, null, 10))
            return v
        }

        private fun compact(ctx: Context, st: HeadphoneState): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_compact)
            bindButtons(ctx, v, st, showLabels = false)
            return v
        }

        private fun full(ctx: Context, st: HeadphoneState): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_full)
            bindButtons(ctx, v, st, showLabels = true)
            v.setTextViewText(R.id.w_status, statusLine(ctx, st))
            val open = PendingIntent.getActivity(
                ctx, 20, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.w_header, open)
            v.setViewVisibility(
                R.id.w_link_dot,
                if (st.link == LinkState.CONNECTED || st.link == LinkState.CONNECTING) View.VISIBLE else View.GONE
            )
            return v
        }

        private fun bindButtons(ctx: Context, v: RemoteViews, st: HeadphoneState, showLabels: Boolean) {
            val shown = st.pendingMode ?: st.mode
            data class B(val root: Int, val icon: Int, val label: Int, val mode: AncMode, val bgOn: Int, val req: Int)
            val buttons = listOf(
                B(R.id.b_nc, R.id.b_nc_icon, R.id.b_nc_label, AncMode.NOISE_CANCELLING, R.drawable.wbtn_on_nc, 1),
                B(R.id.b_amb, R.id.b_amb_icon, R.id.b_amb_label, AncMode.AMBIENT, R.drawable.wbtn_on_ambient, 2),
                B(R.id.b_off, R.id.b_off_icon, R.id.b_off_label, AncMode.OFF, R.drawable.wbtn_on_off, 3),
            )
            for (b in buttons) {
                val selected = b.mode == shown
                v.setInt(b.icon, "setBackgroundResource", if (selected) R.drawable.circle_on else R.drawable.circle_off)
                v.setInt(b.icon, "setColorFilter", ctx.getColor(if (selected) R.color.on_accent else R.color.text_primary))
                v.setTextColor(b.label, ctx.getColor(R.color.text_primary))
                v.setViewVisibility(b.label, if (showLabels) View.VISIBLE else View.GONE)
                v.setOnClickPendingIntent(b.root, servicePi(ctx, ControlService.ACTION_SET, b.mode, b.req))
            }
        }

        private fun servicePi(ctx: Context, action: String, mode: AncMode?, req: Int): PendingIntent {
            val i = ControlService.intent(ctx, action, mode)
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

        fun statusLine(ctx: Context, st: HeadphoneState): String {
            if (st.link == LinkState.CONNECTING) return ctx.getString(R.string.status_connecting)
            if (st.link == LinkState.ERROR && st.lastError != null) return st.lastError
            val parts = ArrayList<String>()
            if (st.batteryLeft >= 0) parts += ctx.getString(R.string.bat_left_short, st.batteryLeft)
            if (st.batteryRight >= 0) parts += ctx.getString(R.string.bat_right_short, st.batteryRight)
            if (st.batteryCase >= 0) parts += ctx.getString(R.string.bat_case_short, st.batteryCase)
            return if (parts.isEmpty()) ctx.getString(R.string.status_tap_to_control) else parts.joinToString("  ·  ")
        }
    }
}
