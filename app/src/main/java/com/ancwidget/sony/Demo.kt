package com.ancwidget.sony

import android.content.Context

/**
 * Sample state used to preview every screen without headphones (automatic screenshots in CI).
 * Started only with the "demo" intent extra; nothing is sent over Bluetooth while it is on.
 */
object Demo {
    /** A touch-sensor description shaped like the one newer earbuds send. */
    private fun touchCaps(): ByteArray {
        val b = ArrayList<Int>()
        fun preset(p: Int, acts: List<Pair<Int, Int>>, custom: List<Triple<Int, Int, List<Int>>>) {
            b += p; b += acts.size; b += custom.size
            acts.forEach { b += it.first; b += it.second }
            custom.forEach { b += it.first; b += it.second; b += it.third.size; b.addAll(it.third) }
        }
        fun key(k: Int, def: Int, custom: Int, vol: Int) {
            b += k; b += 0x00; b += def; b += 4
            preset(0x35, listOf(0x00 to 0x02, 0x01 to 0x43, 0x02 to 0x44, 0x10 to 0x10, 0x03 to vol), emptyList())
            preset(0x20, listOf(0x00 to 0x20, 0x01 to 0x3A, 0x02 to 0x3B, 0x10 to 0x30, 0x03 to vol), emptyList())
            preset(custom, listOf(0x03 to vol), listOf(
                Triple(0x00, 0x02, listOf(0x02, 0x01, 0x20, 0x00)),
                Triple(0x01, 0x00, listOf(0x00, 0x21, 0x43, 0x70)),
                Triple(0x02, 0x00, listOf(0x00, 0x22, 0x44)),
                Triple(0x10, 0x10, listOf(0x10, 0x30, 0x00)),
            ))
            preset(0xFF, listOf(0x03 to vol), emptyList())
        }
        b += 0xF1; b += Touch.TYPE_LIMITED; b += 2
        key(0x00, 0x35, 0x71, 0x24)
        key(0x01, 0x20, 0x72, 0x23)
        return ByteArray(b.size) { b[it].toByte() }
    }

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
                    S.TOUCH_L to 0x35, S.TOUCH_R to 0x72,
                    S.LOADED to 1,
                ),
                fwVersion = "1.3.0",
                devices = listOf(
                    PeerDevice("AA:BB:CC:DD:EE:01", "Jelly Star", connected = true, playback = true),
                    PeerDevice("AA:BB:CC:DD:EE:02", "מחשב נייד", connected = false, playback = false),
                ),
                gs = mapOf(0xD1 to ("SIDETONE_SETTING" to ""), 0xD2 to ("MIC_OPERATION" to "")),
                touchType = Touch.TYPE_LIMITED,
                touchCaps = Touch.hex(touchCaps()),
                touchExt = Touch.hex(Touch.encodeExt(Touch.TYPE_LIMITED, mapOf(
                    0x72 to listOf(
                        Touch.Act(Touch.TAP, 0x20), Touch.Act(Touch.DOUBLE_TAP, 0x21),
                        Touch.Act(Touch.TRIPLE_TAP, 0x22), Touch.Act(Touch.TAP_HOLD, 0x30),
                    ),
                ))),
            )
        }
    }
}
