package com.ancwidget.sony

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Is the phone connected to the earbuds over Bluetooth? Used by the widget, which has no screen of its own
 * to ask from. Read directly when the phone allows it, otherwise remembered from Bluetooth broadcasts.
 */
object BtLink {
    enum class Status { LINKED, NOT_LINKED, BT_OFF, NO_DEVICE, UNKNOWN }

    /** Preview mode for the screenshots. */
    @Volatile var demo: Status? = null

    private const val PREFS = "bt_link"

    @SuppressLint("MissingPermission")
    fun status(ctx: Context): Status {
        demo?.let { return it }
        if (!AncController.hasPermission(ctx)) return Status.UNKNOWN
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return Status.UNKNOWN
        if (!adapter.isEnabled) return Status.BT_OFF
        AncController.init(ctx)
        val dev = AncController.targetDevice() ?: return Status.NO_DEVICE
        val acl = try { dev.javaClass.getMethod("isConnected").invoke(dev) as? Boolean } catch (_: Throwable) { null }
        val linked = acl ?: remembered(ctx, dev.address)
        return when (linked) { true -> Status.LINKED; false -> Status.NOT_LINKED; null -> Status.UNKNOWN }
    }

    fun remember(ctx: Context, address: String, linked: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("address", address).putBoolean("linked", linked).apply()
    }

    private fun remembered(ctx: Context, address: String): Boolean? {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (p.getString("address", null) == address && p.contains("linked")) p.getBoolean("linked", false) else null
    }
}

/** Keeps the widget in step when the earbuds connect or disconnect, or Bluetooth is switched on/off. */
class BtLinkReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        AncController.init(app)
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val dev: BluetoothDevice? = if (android.os.Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                val target = AncController.targetDevice()
                if (dev != null && target != null && dev.address == target.address) {
                    BtLink.remember(app, dev.address, intent.action == BluetoothDevice.ACTION_ACL_CONNECTED)
                }
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> Unit
        }
        AncWidgetProvider.updateAll(app)
    }
}
