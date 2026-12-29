package io.github.lengsukq.opaldesk.extensions.airplay

import java.io.Closeable
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.SecureRandom

/** Packetizes routed Android stereo PCM16LE into complete, authenticated network-order L16 packets. */
internal class AirPlayAudioSender(
    private val peer: InetAddress,
    private val dataPort: Int,
    private val controlPort: Int,
    private val control: DatagramSocket,
    key: ByteArray,
    private val report: (String) -> Unit,
    private val format: AirPlayPcmFormat,
    private val ssrc: Int,
) : Closeable {
    private val media = DatagramSocket(0)
    private val keyCopy = key.copyOf()
    private val samples = ByteArray(AirPlayAudioSession.FRAMES_PER_PACKET * 4)
    private val resampler = if (format == AirPlayPcmFormat.CD) AirPlayPcmResampler() else null
    private val converted = if (resampler != null) ByteArray(65_536) else null
    private val random = SecureRandom()
    private var sequence = random.nextInt()
    private var timestamp = random.nextInt()
    private var counter = 0L
    private var pending = 0
    private var nextSync = 0L
    private var closed = false

    @Synchronized
    fun sendPcm(pcm: ByteArray, length: Int): Boolean {
        if (closed || length !in 1..pcm.size || length % 4 != 0) return false
        if (length > 65_536) return false // maximum frame size of the desktop relay
        val data = converted ?: pcm
        val available = resampler?.convert(pcm, length, data) ?: length
        var offset = 0
        try {
            while (offset < available) {
                val n = minOf(samples.size - pending, available - offset)
                data.copyInto(samples, pending, offset, offset + n)
                pending += n
                offset += n
                if (pending == samples.size) {
                    sendPacket()
                    pending = 0
                }
            }
            return true
        } catch (_: IOException) {
            report("audio stopped: UDP send failed; video continues")
        } catch (_: GeneralSecurityException) {
            report("audio stopped: packet protection unavailable; video continues")
        }
        close()
        return false
    }

    private fun sendPacket() {
        val first = counter == 0L
        val now = System.nanoTime()
        if (first || now - nextSync >= 0) {
            val sync = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
                .put(if (first) 0x90.toByte() else 0x80.toByte()).put(0xD4.toByte()).putShort(7)
                .putInt(timestamp - format.latencyFrames)
                .putLong(AirPlayTimingServer.currentNtpTimestamp()).putInt(timestamp).array()
            control.send(DatagramPacket(sync, sync.size, peer, controlPort))
            nextSync = now + 1_000_000_000L
        }
        val header = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).put(0x80.toByte())
            .put(if (first) 0xE0.toByte() else 0x60.toByte()).putShort(sequence.toShort())
            .putInt(timestamp).putInt(ssrc).array()
        // AudioRecord hands us little-endian native samples; RAOP PCM16 is L16 network byte order.
        var i = 0
        while (i < samples.size) {
            val low = samples[i]
            samples[i] = samples[i + 1]
            samples[i + 1] = low
            i += 2
        }
        val nonce = AirPlayCrypto.nonce64(counter++)
        val sealed = AirPlayCrypto.chachaSeal(keyCopy, nonce, samples, header.copyOfRange(4, 12))
        val bytes = ByteBuffer.allocate(header.size + sealed.size + 8)
            .put(header).put(sealed).put(nonce, 4, 8).array()
        media.send(DatagramPacket(bytes, bytes.size, peer, dataPort))
        if (first) report("audio first RTP packet sent")
        sequence++
        timestamp += AirPlayAudioSession.FRAMES_PER_PACKET
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        media.close()
        control.close()
        keyCopy.fill(0)
        samples.fill(0)
        converted?.fill(0)
        resampler?.clear()
    }
}
