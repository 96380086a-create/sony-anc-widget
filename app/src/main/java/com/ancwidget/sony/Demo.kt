package com.ancwidget.sony

import android.content.Context

/**
 * Sample state used to preview every screen without headphones (automatic screenshots in CI).
 * Started only with the "demo" intent extra; nothing is sent over Bluetooth while it is on.
 */
object Demo {
    fun install(ctx: Context) {
        AncController.init(ctx)
        AncController.demo = true
        StateStore.update(ctx) {
            HeadphoneState(
                mode = AncMode.NOISE_CANCELLING, ambientLevel = 14, focusOnVoice = true,
                autoAmbient = true, autoAmbientSensitivity = 0, supportsAutoAmbient = true,
                batteryLeft = 80, batteryRight = 70, batteryCase = 60, chargingCase = true,
                link = LinkState.CONNECTED, updatedAt = System.currentTimeMillis(),
                eqSupported = true, eqPreset = 0x31, eqBands = EqPresets.byCode(0x31)!!.defaults,
                bgmSupported = true, stcSupported = true, bgmOn = false, bgmRoom = 1,
                codec = 0x10, dseeType = 0x02, dseeShown = true,
                settings = mapOf(
                    S.DSEE to 0x01, S.CONN_PRIOR to 0x00, S.TOUCH_L to 0x35, S.TOUCH_R to 0x20,
                    S.NC_TOGGLE to 0x01, S.HEAD_GESTURE to S.ON, S.AUTO_PAUSE to S.ON, S.VOICE_ASSIST to 0x30,
                    S.BATTERY_SAFE to S.ON, S.CARING_CHARGE to S.OFF, S.AUTO_OFF to 0x10, S.AUTO_OFF_LAST to 0x10,
                    S.VG_ON to S.ON, S.VG_VOL to 0, S.SRC_SWITCH to 1,
                    S.STC to S.ON, S.STC_SENS to 0, S.STC_TIME to 1,
                    S.gsKey(0xD1) to S.ON, S.gsKey(0xD2) to S.OFF,
                    S.LOADED to 1,
                ),
                fwVersion = "1.3.0",
                devices = listOf(
                    PeerDevice("AA:BB:CC:DD:EE:01", "Jelly Star", connected = true, playback = true),
                    PeerDevice("AA:BB:CC:DD:EE:02", "מחשב נייד", connected = false, playback = false),
                ),
                gs = mapOf(0xD1 to ("SIDETONE_SETTING" to ""), 0xD2 to ("MIC_OPERATION" to "")),
            )
        }
    }
}
