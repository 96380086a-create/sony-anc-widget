package com.ancwidget.sony

import java.io.ByteArrayOutputStream

/**
 * Sony headphones RFCOMM framing ("MDR" protocol v2), as documented by the
 * open-source projects Gadgetbridge and BudsLink.
 *
 * Frame: 0x3E | type | seq | len(4, BE) | payload | checksum | 0x3C
 * Bytes between the markers are escaped with 0x3D and masked with 0xEF.
 */
object SonyProtocol {
    const val HEADER: Int = 0x3E
    const val TRAILER: Int = 0x3C
    const val ESCAPE: Int = 0x3D
    const val ESCAPE_MASK: Int = 0xEF

    const val TYPE_ACK: Int = 0x01
    const val TYPE_COMMAND_1: Int = 0x0C
    const val TYPE_COMMAND_2: Int = 0x0E

    // Payload codes (command type 1)
    const val GET_PROTOCOL_INFO = 0x00
    const val RET_PROTOCOL_INFO = 0x01
    const val GET_SUPPORT_FUNCTION = 0x06
    const val RET_SUPPORT_FUNCTION = 0x07
    const val POWER_GET_STATUS = 0x22
    const val POWER_RET_STATUS = 0x23
    const val POWER_NTFY_STATUS = 0x25
    const val NCASM_GET_PARAM = 0x66
    const val NCASM_RET_PARAM = 0x67
    const val NCASM_SET_PARAM = 0x68
    const val NCASM_NTFY_PARAM = 0x69

    const val COMMON_GET_STATUS = 0x12
    const val COMMON_RET_STATUS = 0x13
    const val COMMON_NTFY_STATUS = 0x15
    const val POWER_SET_STATUS = 0x24
    const val EQEBB_GET_PARAM = 0x56
    const val EQEBB_RET_PARAM = 0x57
    const val EQEBB_SET_PARAM = 0x58
    const val EQEBB_NTFY_PARAM = 0x59
    const val AUDIO_GET_PARAM = 0xE6
    const val AUDIO_RET_PARAM = 0xE7
    const val AUDIO_SET_PARAM = 0xE8
    const val AUDIO_NTFY_PARAM = 0xE9

    // Audio inquiry types (listening mode)
    const val AUDIO_BGM = 0x03
    const val AUDIO_BGM_AND_ERRORCODE = 0x09

    // Common status inquiry types
    const val STATUS_CODEC = 0x02
    const val STATUS_UPSCALING = 0x03

    // Battery inquiry types
    const val BATTERY_SINGLE = 0x00
    const val BATTERY_DUAL = 0x01
    const val BATTERY_CASE = 0x02
    const val BATTERY_SINGLE_THD = 0x08
    const val BATTERY_DUAL_THD = 0x09
    const val BATTERY_CASE_THD = 0x0A

    // NC/ASM inquiry types
    const val ASM_NC_ASM_AUTO_NC_MODE_SWITCH = 0x15      // with wind-noise byte
    const val ASM_DUAL_NC_MODE_SWITCH = 0x17
    const val ASM_DUAL_NC_MODE_SWITCH_NA = 0x19          // WF-1000XM6 / WH-1000XM6
    const val ASM_ON_OFF = 0x21
    const val ASM_SEAMLESS = 0x22
    const val ASM_BUTTON = 0x30

    // Support-function ids
    const val FN_LR_BATTERY = 0x21
    const val FN_CRADLE_BATTERY = 0x22
    const val FN_SINGLE_BATTERY_THD = 0x28
    const val FN_LR_BATTERY_THD = 0x29
    const val FN_CRADLE_BATTERY_THD = 0x2A
    const val FN_ASM_LEVEL = 0x67
    const val FN_NC_ASM_AUTO = 0x68
    const val FN_NC_ASM_DUAL = 0x6B
    const val FN_NC_ASM_DUAL_NA = 0x6D
    const val FN_SMART_TALKING_TYPE2 = 0xFC
    const val FN_ASSIGNABLE = 0xF3
    const val FN_ASSIGNABLE_LIMITED = 0xFE
    const val FN_CODEC_INDICATOR = 0x12
    const val FN_UPSCALING_INDICATOR = 0x13
    const val FN_BGM = 0xE4
    const val FN_BGM_ERRORCODE = 0xEB
    val FN_EQ = 0x50..0x57

    fun encode(type: Int, seq: Int, payload: ByteArray): ByteArray {
        val body = ByteArray(6 + payload.size)
        body[0] = type.toByte()
        body[1] = seq.toByte()
        val len = payload.size
        body[2] = (len ushr 24).toByte()
        body[3] = (len ushr 16).toByte()
        body[4] = (len ushr 8).toByte()
        body[5] = len.toByte()
        System.arraycopy(payload, 0, body, 6, len)

        var sum = 0
        for (b in body) sum = (sum + (b.toInt() and 0xFF)) and 0xFF

        val out = ByteArrayOutputStream(body.size + 8)
        out.write(HEADER)
        escapeInto(out, body)
        escapeInto(out, byteArrayOf(sum.toByte()))
        out.write(TRAILER)
        return out.toByteArray()
    }

    private fun escapeInto(out: ByteArrayOutputStream, bytes: ByteArray) {
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            if (v == HEADER || v == TRAILER || v == ESCAPE) {
                out.write(ESCAPE)
                out.write(v and ESCAPE_MASK)
            } else {
                out.write(v)
            }
        }
    }

    class Frame(val type: Int, val seq: Int, val payload: ByteArray)

    /** Decodes one raw frame including the 0x3E / 0x3C markers. Returns null if invalid. */
    fun decode(raw: ByteArray): Frame? {
        if (raw.size < 9) return null
        if ((raw[0].toInt() and 0xFF) != HEADER) return null
        if ((raw[raw.size - 1].toInt() and 0xFF) != TRAILER) return null

        val un = ByteArrayOutputStream(raw.size)
        var i = 1
        while (i < raw.size - 1) {
            val v = raw[i].toInt() and 0xFF
            if (v == ESCAPE) {
                i++
                if (i >= raw.size - 1) return null
                un.write((raw[i].toInt() and 0xFF) or ESCAPE_MASK.inv() and 0xFF)
            } else {
                un.write(v)
            }
            i++
        }
        val m = un.toByteArray()
        if (m.size < 7) return null
        var sum = 0
        for (k in 0 until m.size - 1) sum = (sum + (m[k].toInt() and 0xFF)) and 0xFF
        if (sum != (m[m.size - 1].toInt() and 0xFF)) return null

        val len = ((m[2].toInt() and 0xFF) shl 24) or ((m[3].toInt() and 0xFF) shl 16) or
                ((m[4].toInt() and 0xFF) shl 8) or (m[5].toInt() and 0xFF)
        if (len < 0 || 6 + len > m.size - 1) return null
        return Frame(m[0].toInt() and 0xFF, m[1].toInt() and 0xFF, m.copyOfRange(6, 6 + len))
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }
}
