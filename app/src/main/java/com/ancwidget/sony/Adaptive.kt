package com.ancwidget.sony

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/**
 * Adaptive sound control: changes the noise-cancelling mode by what you are doing
 * (staying, walking, running, travelling), using the phone's activity recognition.
 */
object Adaptive {
    enum class Activity(val key: String, val title: String, val types: IntArray, val defMode: AncMode, val defLevel: Int) {
        STAYING("still", "במקום", intArrayOf(DetectedActivity.STILL), AncMode.NOISE_CANCELLING, 10),
        WALKING("walk", "בהליכה", intArrayOf(DetectedActivity.WALKING), AncMode.AMBIENT, 12),
        RUNNING("run", "בריצה", intArrayOf(DetectedActivity.RUNNING), AncMode.AMBIENT, 16),
        TRAVEL("travel", "בנסיעה", intArrayOf(DetectedActivity.IN_VEHICLE, DetectedActivity.ON_BICYCLE), AncMode.NOISE_CANCELLING, 10);

        companion object {
            fun ofType(t: Int) = entries.firstOrNull { t in it.types }
            fun ofKey(k: String?) = entries.firstOrNull { it.key == k }
        }
    }

    private const val PREFS = "adaptive"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context) = prefs(ctx).getBoolean("enabled", false)
    fun mode(ctx: Context, a: Activity) = AncMode.of(prefs(ctx).getInt("mode_${a.key}", a.defMode.code))
    fun level(ctx: Context, a: Activity) = prefs(ctx).getInt("level_${a.key}", a.defLevel)
    fun current(ctx: Context) = Activity.ofKey(prefs(ctx).getString("current", null))

    fun setChoice(ctx: Context, a: Activity, mode: AncMode, level: Int) {
        prefs(ctx).edit().putInt("mode_${a.key}", mode.code).putInt("level_${a.key}", level).apply()
        if (isEnabled(ctx) && current(ctx) == a) AncController.execute(ctx, AncController.Action.Apply(mode, level))
    }

    fun reset(ctx: Context, a: Activity) =
        prefs(ctx).edit().remove("mode_${a.key}").remove("level_${a.key}").apply()

    fun hasPermission(ctx: Context) = Build.VERSION.SDK_INT < 29 ||
        ctx.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun pendingIntent(ctx: Context): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, 77, Intent(ctx, AdaptiveReceiver::class.java).setAction("com.ancwidget.sony.ACTIVITY"), flags)
    }

    @SuppressLint("MissingPermission")
    fun setEnabled(ctx: Context, on: Boolean) {
        val enable = on && hasPermission(ctx)
        prefs(ctx).edit().putBoolean("enabled", enable).apply()
        val client = ActivityRecognition.getClient(ctx)
        if (enable) {
            val transitions = Activity.entries.flatMap { a -> a.types.map { t ->
                ActivityTransition.Builder().setActivityType(t)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER).build()
            } }
            try {
                client.requestActivityTransitionUpdates(ActivityTransitionRequest(transitions), pendingIntent(ctx))
                    .addOnSuccessListener { Log.d("adaptive: listening for activity changes") }
                    .addOnFailureListener {
                        Log.d("adaptive: request failed: $it")
                        prefs(ctx).edit().putBoolean("enabled", false).apply()
                    }
            } catch (e: Exception) {
                Log.d("adaptive: request failed: $e")
                prefs(ctx).edit().putBoolean("enabled", false).apply()
            }
        } else {
            try { client.removeActivityTransitionUpdates(pendingIntent(ctx)) } catch (e: Exception) { Log.d("adaptive: remove failed: $e") }
            prefs(ctx).edit().remove("current").apply()
        }
    }

    /** Re-registers after reboot / app update (registrations do not survive those). */
    fun restore(ctx: Context) { if (isEnabled(ctx)) setEnabled(ctx, true) }

    @SuppressLint("MissingPermission")
    private fun headphonesConnected(ctx: Context): Boolean = try {
        val bm = ctx.getSystemService(BluetoothManager::class.java)
        bm?.adapter?.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
    } catch (_: SecurityException) { false }

    fun onActivity(ctx: Context, a: Activity, done: () -> Unit) {
        val previous = current(ctx)
        prefs(ctx).edit().putString("current", a.key).apply()
        Log.d("adaptive: activity ${a.key}")
        if (previous == a || !AncController.hasPermission(ctx) || !headphonesConnected(ctx)) { done(); return }
        AncController.execute(ctx, AncController.Action.Apply(mode(ctx, a), level(ctx, a)))
        // keep the receiver alive long enough for the connection + command
        Handler(Looper.getMainLooper()).postDelayed(done, 8_000)
    }
}

class AdaptiveReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val last = result.transitionEvents.lastOrNull { it.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER } ?: return
        val a = Adaptive.Activity.ofType(last.activityType) ?: return
        if (!Adaptive.isEnabled(ctx)) return
        val pending = goAsync()
        AncController.init(ctx)
        Adaptive.onActivity(ctx.applicationContext, a) { pending.finish() }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Adaptive.restore(ctx.applicationContext)
    }
}
