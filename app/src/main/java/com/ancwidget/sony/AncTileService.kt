package com.ancwidget.sony

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class AncTileService : TileService() {

    private val listener: (HeadphoneState) -> Unit = { render(it) }

    override fun onStartListening() {
        super.onStartListening()
        AncController.init(this)
        AncController.addListener(listener)
        render(StateStore.get(this))
    }

    override fun onStopListening() {
        AncController.removeListener(listener)
        super.onStopListening()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        if (!AncController.hasPermission(this)) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(
                    PendingIntent.getActivity(this, 30, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(i)
            }
            return
        }
        ControlService.start(this, ControlService.ACTION_CYCLE)
    }

    private fun render(st: HeadphoneState) {
        val tile = qsTile ?: return
        val shown = st.pendingMode ?: st.mode
        val iconRes = when (shown) {
            AncMode.NOISE_CANCELLING -> R.drawable.ic_mode_nc
            AncMode.AMBIENT -> R.drawable.ic_mode_ambient
            AncMode.OFF -> R.drawable.ic_mode_off
            AncMode.UNKNOWN -> R.drawable.ic_earbud_tile
        }
        tile.icon = Icon.createWithResource(this, iconRes)
        tile.label = AncWidgetProvider.modeShort(this, shown)
        tile.state = when (shown) {
            AncMode.NOISE_CANCELLING, AncMode.AMBIENT -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = when (st.link) {
                LinkState.CONNECTING -> getString(R.string.status_connecting)
                LinkState.ERROR -> getString(R.string.status_error_short)
                else -> if (st.batteryLeft >= 0 && st.batteryRight >= 0)
                    getString(R.string.tile_battery, minOf(st.batteryLeft, st.batteryRight))
                else getString(R.string.app_short)
            }
        }
        tile.updateTile()
    }
}
