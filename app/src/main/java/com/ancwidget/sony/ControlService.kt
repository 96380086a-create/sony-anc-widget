package com.ancwidget.sony

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Short-lived foreground service: started by the widget / tile, performs the command while the
 * app is allowed to run in the background, and stops as soon as the connection is released
 * (usually within ~8 seconds, before Android even shows its notification).
 */
class ControlService : Service() {

    companion object {
        const val ACTION_SET = "com.ancwidget.sony.SET"
        const val ACTION_CYCLE = "com.ancwidget.sony.CYCLE"
        const val ACTION_REFRESH = "com.ancwidget.sony.REFRESH"
        const val ACTION_AMBIENT = "com.ancwidget.sony.AMBIENT"
        const val ACTION_STC = "com.ancwidget.sony.STC"
        const val EXTRA_MODE = "mode"
        const val EXTRA_DELTA = "delta"
        private const val CHANNEL = "control"

        fun intent(ctx: Context, action: String, mode: AncMode? = null): Intent =
            Intent(ctx, ControlService::class.java).setAction(action).apply {
                if (mode != null) putExtra(EXTRA_MODE, mode.code)
            }

        /** Starts the service; falls back to running directly if the system refuses. */
        fun start(ctx: Context, action: String, mode: AncMode? = null) {
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent(ctx, action, mode))
                else ctx.startService(intent(ctx, action, mode))
            } catch (e: Exception) {
                Log.d("service start refused ($e), running inline")
                AncController.execute(ctx, toAction(ctx, action, mode, 0))
            }
        }

        fun toAction(ctx: Context, action: String?, mode: AncMode?, delta: Int): AncController.Action = when (action) {
            ACTION_SET -> if (mode != null && mode != AncMode.UNKNOWN) AncController.Action.SetMode(mode) else AncController.Action.Refresh
            ACTION_CYCLE -> AncController.Action.Cycle
            ACTION_AMBIENT -> {
                // − / + on the widget: change the ambient level and listen to the surroundings at it
                val level = (StateStore.get(ctx).ambientLevel + delta).coerceIn(1, 20)
                AncController.Action.Apply(AncMode.AMBIENT, level)
            }
            ACTION_STC -> {
                val on = S.isOn(StateStore.get(ctx).settings[S.STC])
                AncController.Action.SetSetting(S.STC, S.onOff(!on))
            }
            else -> AncController.Action.Refresh
        }
    }

    private val idle: () -> Unit = {
        stopForegroundCompat()
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AncController.addIdleListener(idle)
    }

    override fun onDestroy() {
        AncController.removeIdleListener(idle)
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ok = goForeground()
        val mode = intent?.getIntExtra(EXTRA_MODE, -1)?.let { AncMode.of(it) }
        if (ok) {
            AncController.execute(this, toAction(this, intent?.action, mode, intent?.getIntExtra(EXTRA_DELTA, 0) ?: 0))
        } else {
            // Could not become a foreground service (usually: Bluetooth permission not granted yet).
            AncController.execute(this, AncController.Action.Refresh) // reports the error on the widget
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_MIN)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = Notification.Builder(this, CHANNEL)
        val n = builder
            .setSmallIcon(R.drawable.ic_earbud_tile)
            .setContentTitle(getString(R.string.notif_title))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        return try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(1, n)
            }
            true
        } catch (e: Exception) {
            Log.d("startForeground failed: $e")
            false
        }
    }

    private fun stopForegroundCompat() {
        stopForeground(STOP_FOREGROUND_REMOVE)
    }
}
