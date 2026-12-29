package io.github.lengsukq.opaldesk.extensions.airplay

import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * UDP NTP timing responder for AirPlay mirroring sessions.
 * Answers 32-byte timing requests (payload type 0xD2) with 32-byte timing replies (0xD3)
 * carrying 64-bit NTP 32.32 timestamps.
 */
internal class AirPlayTimingServer(
    private val allowedPeer: InetAddress? = null,
    private val socketFactory: () -> DatagramSocket = { DatagramSocket(0) },
) : Closeable {
    private val running = AtomicBoolean(false)
    @Volatile private var socket: DatagramSocket? = null
    @Volatile private var thread: Thread? = null

    val port: Int
        get() = socket?.localPort ?: 0

    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return false
        return try {
            val s = socketFactory()
            s.soTimeout = 1000
            socket = s
            thread = Thread({ serveLoop(s) }, "airplay-timing").apply {
                isDaemon = true
                start()
            }
            true
        } catch (_: IOException) {
            running.set(false)
            false
        }
    }

    private fun serveLoop(s: DatagramSocket) {
        val buf = ByteArray(64)
        val packet = DatagramPacket(buf, buf.size)
        while (running.get()) {
            try {
                packet.length = buf.size
                s.receive(packet)
                if (allowedPeer != null && packet.address != allowedPeer) continue
                if (packet.length < 32) continue
                val receiveNtp = currentNtpTimestamp()
                val reply = buildTimingReply(buf, receiveNtp, currentNtpTimestamp()) ?: continue
                s.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
            } catch (_: IOException) {
                // Socket timeout or closed
            }
        }
    }

    override fun close() {
        running.set(false)
        runCatching { socket?.close() }
        socket = null
        thread?.interrupt()
        thread = null
    }

    companion object {
        private const val NTP_EPOCH_OFFSET_SECS = 2_208_988_800L

        internal fun currentNtpTimestamp(nowMs: Long = System.currentTimeMillis()): Long {
            val secs = (nowMs / 1000L) + NTP_EPOCH_OFFSET_SECS
            val frac = ((nowMs % 1000L) shl 32) / 1000L
            return (secs shl 32) or (frac and 0xFFFF_FFFFL)
        }

        internal fun buildTimingReply(request: ByteArray, receiveNtp: Long, transmitNtp: Long): ByteArray? {
            if (request.size < 32) return null
            val payloadType = request[1].toInt() and 0x7F
            if (payloadType != 0x52) return null // 0xD2 & 0x7F == 0x52
            val out = ByteArray(32)
            out[0] = 0x80.toByte()
            out[1] = 0xD3.toByte()
            out[2] = request[2]
            out[3] = request[3]
            // Copy client transmit timestamp (24..31) into reference timestamp (8..15)
            System.arraycopy(request, 24, out, 8, 8)
            val bb = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
            bb.putLong(16, receiveNtp)
            bb.putLong(24, transmitNtp)
            return out
        }
    }
}
