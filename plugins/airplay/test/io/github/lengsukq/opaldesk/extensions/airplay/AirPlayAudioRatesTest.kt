package io.github.lengsukq.opaldesk.extensions.airplay

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.*
import org.junit.Test

class AirPlayAudioRatesTest {
    private val loop = InetAddress.getLoopbackAddress()
    private val mediaKey = ByteArray(32) { it.toByte() }
    private val id = 0xf4325ab1L

    @Test fun recordedAppleTvCapabilitiesSelect44100AndResampleOnWire() {
        val capabilities = mapOf("lowLatencyAudioStream" to 0, "screenStream" to 21_235_712,
            "audioStream" to 21_235_712, "bufferStream" to 14_680_064)
        val plist = BinaryPlist.encode(mapOf("model" to "AppleTV6,2", "supportedFormats" to capabilities))
        val receiver = requireNotNull(AirPlayConnector.parseManualReceiver("127.0.0.1"))
        val probe = AirPlayInfoProbe.parseInfoPlist(plist, 7000, receiver)
        assertEquals(0x1440800L, probe.realtimeAudioFormats)
        DatagramSocket(0, loop).use { media ->
            DatagramSocket(0, loop).use { timing ->
                media.soTimeout = 1000
                timing.soTimeout = 1000
                val offered = mutableListOf<Int>()
                val sender = AirPlayAudioSession.open(loop, id, mediaKey, {
                    val offer = stream(it)
                    offered += (offer["sr"] as Number).toInt()
                    assertEquals(0x800, (offer["audioFormat"] as Number).toInt())
                    assertEquals(11_025, (offer["latencyMin"] as Number).toInt())
                    reply(media.localPort, timing.localPort)
                }, {}, probe.realtimeAudioFormats)
                requireNotNull(sender).use { s ->
                    // 384 native frames -> 353 samples at 44.1k; only one full 352-frame RTP packet.
                    repeat(6) { assertTrue(s.sendPcm(native(64), 64 * 4)) }
                    val p = DatagramPacket(ByteArray(1536), 1536).also(media::receive)
                    val sync = DatagramPacket(ByteArray(32), 32).also(timing::receive)
                    val clock = ByteBuffer.wrap(sync.data)
                    assertEquals(11_025, clock.getInt(16) - clock.getInt(4))
                    val header = ByteBuffer.wrap(p.data)
                    assertEquals(id.toInt(), header.getInt(8))
                    val nonce = ByteArray(12)
                    p.data.copyInto(nonce, 4, p.length - 8, p.length)
                    val decoder = Cipher.getInstance("ChaCha20-Poly1305")
                    decoder.init(Cipher.DECRYPT_MODE, SecretKeySpec(mediaKey, "ChaCha20"), IvParameterSpec(nonce))
                    decoder.updateAAD(p.data, 4, 8)
                    val samples = ByteBuffer.wrap(decoder.doFinal(p.data, 12, p.length - 20))
                    assertEquals(1408, samples.remaining())
                    samples.position(80 * 4) // past the FIR startup transient
                    while (samples.hasRemaining()) {
                        assertEquals(9_000, samples.short.toInt())
                        assertEquals(-4_000, samples.short.toInt())
                    }
                }
                assertEquals(listOf(44_100), offered)
            }
        }
    }

    @Test fun unknownReceiverCanReject48kOnceButNeverRetriesAuthenticationOrMalformedPorts() {
        val root = BinaryPlist.encode(mapOf("supportedAudioFormatsExtended" to mapOf("bufferStream" to listOf(21, 22))))
        val probe = AirPlayInfoProbe.parseInfoPlist(root, 7000, requireNotNull(AirPlayConnector.parseManualReceiver("127.0.0.1")))
        assertNull(probe.realtimeAudioFormats) // The buffered stream does not tell us about type 96.
        val attempts = mutableListOf<Int>()
        val audio = AirPlayAudioSession.open(loop, id, mediaKey, {
            val rate = (stream(it)["sr"] as Number).toInt()
            attempts += rate
            if (rate == 48_000) AirPlayRtspResponse(415, "Unsupported", emptyMap(), byteArrayOf()) else reply(7100, 7101)
        }, {}, probe.realtimeAudioFormats)
        requireNotNull(audio).close()
        assertEquals(listOf(48_000, 44_100), attempts)
        for (reply in listOf(AirPlayRtspResponse(403, "Forbidden", emptyMap(), byteArrayOf()), reply(7100, 0))) {
            attempts.clear()
            assertNull(AirPlayAudioSession.open(loop, id, mediaKey, {
                attempts += (stream(it)["sr"] as Number).toInt()
                reply
            }, {}))
            assertEquals(listOf(48_000), attempts)
        }
        assertNull(AirPlayAudioSession.open(loop, id, mediaKey, { error("Must not offer any unsupported stream") }, {}, 0x40000))
    }

    @Test fun filteringKeepsChannelSeparationAndDurationAcrossArbitraryCaptureBoundaries() {
        val input = native(48_000)
        val source = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        repeat(48_000) { frame ->
            // Left = DC + signal above target Nyquist, right = fixed DC. No music or capture needed.
            source.putShort(frame * 4, (9_000 + if (frame % 2 == 0) 17_000 else -17_000).toShort())
        }
        val whole = ByteArray(input.size)
        val produced = AirPlayPcmResampler().convert(input, input.size, whole)
        assertEquals(44_100 * 4, produced)
        val split = ByteArrayOutputStream()
        val resampler = AirPlayPcmResampler()
        var offset = 0
        val sizes = listOf(1, 53, 97, 352, 480, 257)
        var callback = 0
        while (offset < input.size) {
            val length = minOf(input.size - offset, sizes[callback++ % sizes.size] * 4)
            val out = ByteArray(length)
            val n = resampler.convert(input.copyOfRange(offset, offset + length), length, out)
            split.write(out, 0, n)
            offset += length
        }
        assertArrayEquals(whole.copyOf(produced), split.toByteArray())
        val samples = ByteBuffer.wrap(split.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        samples.position(128 * 4)
        while (samples.hasRemaining()) {
            assertTrue(kotlin.math.abs(samples.short.toInt() - 9_000) <= 16)
            assertEquals(-4_000, samples.short.toInt())
        }
    }

    private fun native(frames: Int): ByteArray = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        .apply { repeat(frames) { putShort(9_000); putShort(-4_000) } }.array()

    private fun stream(root: Map<String, Any?>) = (root.getValue("streams") as List<*>).single() as Map<*, *>

    private fun reply(media: Int, control: Int): AirPlayRtspResponse {
        val stream = mapOf("type" to 96, "dataPort" to media, "controlPort" to control)
        return AirPlayRtspResponse(200, "OK", emptyMap(), BinaryPlist.encode(mapOf("streams" to listOf(stream))))
    }
}
