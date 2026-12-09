package com.ancwidget.sony

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** One RFCOMM connection to the headphones. All public methods are blocking. */
class SonySession(
    private val device: BluetoothDevice,
    private val onPayload: (Int, ByteArray) -> Unit,
    private val onClosed: (SonySession) -> Unit,
) {
    companion object {
        val UUID_V2: UUID = UUID.fromString("956C7B26-D49A-4BA8-B03F-B17D393CB6E2")
        val UUID_V1: UUID = UUID.fromString("96CC203E-5068-46AD-B32D-E316F5E069BA")
        private const val ACK_TIMEOUT_MS = 450L
    }

    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private var reader: Thread? = null
    private var seq = 0
    private val writeLock = Any()
    private val acks = LinkedBlockingQueue<Int>()

    @Volatile private var waitingCode = -1
    @Volatile private var waitingType = SonyProtocol.TYPE_COMMAND_1
    private val waitQueue = LinkedBlockingQueue<ByteArray>()
    @Volatile var isOpen = false
        private set

    @SuppressLint("MissingPermission")
    @Throws(IOException::class)
    fun open() {
        var lastError: IOException? = null
        // Two attempts only: each failed connect can take several seconds when the earbuds are away.
        val attempts = listOf<() -> BluetoothSocket>(
            { device.createRfcommSocketToServiceRecord(UUID_V2) },
            { device.createRfcommSocketToServiceRecord(UUID_V1) },
        )
        for (make in attempts) {
            var s: BluetoothSocket? = null
            try {
                s = make()
                s.connect()
                socket = s
                break
            } catch (e: IOException) {
                lastError = e
                try { s?.close() } catch (_: IOException) {}
            }
        }
        val s = socket ?: throw (lastError ?: IOException("connect failed"))
        input = s.inputStream
        output = s.outputStream
        isOpen = true
        seq = 0
        reader = Thread({ readLoop() }, "sony-reader").also { it.isDaemon = true; it.start() }
        Log.d("RFCOMM connected")
    }

    fun close() {
        if (!isOpen && socket == null) return
        isOpen = false
        try { socket?.close() } catch (_: IOException) {}
        socket = null
        reader?.interrupt()
        reader = null
    }

    private fun readLoop() {
        val buf = ByteArray(1024)
        val frame = ByteArrayOutputStream()
        var inFrame = false
        try {
            val ins = input ?: return
            while (isOpen) {
                val n = ins.read(buf)
                if (n < 0) break
                for (k in 0 until n) {
                    val v = buf[k].toInt() and 0xFF
                    if (v == SonyProtocol.HEADER) {
                        // start of a frame (also re-syncs if a previous frame was cut off)
                        inFrame = true; frame.reset(); frame.write(v)
                    } else if (inFrame) {
                        frame.write(v)
                        if (v == SonyProtocol.TRAILER) {
                            inFrame = false
                            handleFrame(frame.toByteArray())
                        }
                    }
                }
            }
        } catch (e: IOException) {
            if (isOpen) Log.d("read ended: ${e.message}")
        } finally {
            val wasOpen = isOpen
            close()
            if (wasOpen) Log.d("connection closed by headphones")
            onClosed(this)
        }
    }

    private fun handleFrame(raw: ByteArray) {
        val f = SonyProtocol.decode(raw) ?: run { Log.d("bad frame ${SonyProtocol.hex(raw)}"); return }
        if (f.type == SonyProtocol.TYPE_ACK) {
            acks.offer(f.seq)
            return
        }
        // Acknowledge every command we receive
        writeRaw(SonyProtocol.encode(SonyProtocol.TYPE_ACK, 1 - f.seq, ByteArray(0)))
        if (f.payload.isEmpty()) return
        Log.d((if (f.type == SonyProtocol.TYPE_COMMAND_2) "<<2 " else "<< ") + SonyProtocol.hex(f.payload))
        if (f.type == SonyProtocol.TYPE_COMMAND_1 || f.type == SonyProtocol.TYPE_COMMAND_2) {
            if (f.type == waitingType && (f.payload[0].toInt() and 0xFF) == waitingCode) waitQueue.offer(f.payload)
            try { onPayload(f.type, f.payload) } catch (t: Throwable) { Log.d("parse error: $t") }
        }
    }

    private fun writeRaw(bytes: ByteArray) {
        synchronized(writeLock) {
            try {
                output?.write(bytes)
                output?.flush()
            } catch (e: IOException) {
                Log.d("write failed: ${e.message}")
            }
        }
    }

    /** Sends a command and waits briefly for the ACK. */
    fun send(payload: ByteArray, type: Int = SonyProtocol.TYPE_COMMAND_1) {
        if (!isOpen) throw IOException("not connected")
        acks.clear()
        val s: Int
        synchronized(writeLock) { s = seq; seq = 1 - seq }
        Log.d((if (type == SonyProtocol.TYPE_COMMAND_2) ">>2 " else ">> ") + SonyProtocol.hex(payload))
        writeRaw(SonyProtocol.encode(type, s, payload))
        acks.poll(ACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    /** Sends a request and waits for the reply whose first byte is [replyCode]. */
    fun request(
        payload: ByteArray, replyCode: Int, timeoutMs: Long = 1500,
        type: Int = SonyProtocol.TYPE_COMMAND_1,
    ): ByteArray? {
        waitQueue.clear()
        waitingType = type
        waitingCode = replyCode
        try {
            send(payload, type)
            return waitQueue.poll(timeoutMs, TimeUnit.MILLISECONDS)
        } finally {
            waitingCode = -1
        }
    }
}
