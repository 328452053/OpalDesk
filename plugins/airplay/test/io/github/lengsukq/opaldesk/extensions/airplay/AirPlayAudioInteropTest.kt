package io.github.lengsukq.opaldesk.extensions.airplay

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class AirPlayAudioInteropTest {
    private val loopback = InetAddress.getLoopbackAddress()
    private val mediaId = 987654321L
    private val key = ByteArray(32) { (it + 71).toByte() }

    @Test fun authenticatedSetupAndPeerReceiveExactDesktopSamplesAndClock() {
        DatagramSocket(0, loopback).use { media ->
            DatagramSocket(0, loopback).use { control ->
                ServerSocket(0, 1, loopback).use { server ->
                    val write = ByteArray(32) { (it + 17).toByte() }
                    val read = ByteArray(32) { (it + 123).toByte() }
                    val responder = FutureTask(Callable {
                        server.accept().use { socket ->
                            socket.soTimeout = 2000
                            val input = HapEncryptedInputStream(socket.getInputStream(), write)
                            val output = HapEncryptedOutputStream(socket.getOutputStream(), read)
                            val headers = ByteArrayOutputStream()
                            while (!headers.toString("US-ASCII").endsWith("\r\n\r\n")) {
                                val byte = input.read()
                                check(byte >= 0 && headers.size() < 8192)
                                headers.write(byte)
                            }
                            val http = headers.toString("US-ASCII")
                            assertTrue(http.startsWith("SETUP rtsp://localhost/test RTSP/1.0"))
                            val count = Regex("Content-Length: ([0-9]+)").find(http)!!.groupValues[1].toInt()
                            val body = ByteArray(count)
                            java.io.DataInputStream(input).readFully(body)
                            val root = BinaryPlist.decode(body) as Map<*, *>
                            val offered = (root["streams"] as List<*>).single() as Map<*, *>
                            checkOffer(offered)
                            val reply = reply(media.localPort, control.localPort)
                            output.write("RTSP/1.0 200 OK\r\nContent-Length: ${reply.body.size}\r\n\r\n".toByteArray())
                            output.write(reply.body)
                            output.flush()
                            offered
                        }
                    })
                    Thread(responder, "airplay-reference-peer").apply { isDaemon = true; start() }
                    AirPlayRtspClient(Socket(loopback, server.localPort), "session", "test", 2000).use { rtsp ->
                        rtsp.enableEncryption(write, read)
                        val events = mutableListOf<String>()
                        val sender = AirPlayAudioSession.open(loopback, mediaId, key,
                            { rtsp.setupEncryptedAudio("rtsp://localhost/test", it) }, events::add)
                        val offered = responder.get(3, TimeUnit.SECONDS)
                        requireNotNull(sender).use {
                            val pcm = ByteArray(2816) { ((it * 39 + 17) and 255).toByte() }
                            // Android capture callbacks need not align with the negotiated 352-frame packet size.
                            assertTrue(it.sendPcm(pcm.copyOfRange(0, 480), 480))
                            media.soTimeout = 75
                            assertThrows(SocketTimeoutException::class.java) { next(media) }
                            assertTrue(it.sendPcm(pcm.copyOfRange(480, pcm.size), pcm.size - 480))
                            media.soTimeout = 1500
                            control.soTimeout = 1500
                            val sync = next(control)
                            val first = next(media)
                            val second = next(media)
                            assertEquals((offered["controlPort"] as Number).toInt(), sync.port)
                            val firstBytes = first.data.copyOf(first.length)
                            val secondBytes = second.data.copyOf(second.length)
                            val h1 = ByteBuffer.wrap(firstBytes)
                            val h2 = ByteBuffer.wrap(secondBytes)
                            assertEquals(0x80, firstBytes[0].toInt() and 255)
                            assertEquals(0xE0, firstBytes[1].toInt() and 255)
                            assertEquals(0x60, secondBytes[1].toInt() and 255)
                            assertEquals((h1.getShort(2) + 1).toShort(), h2.getShort(2))
                            assertEquals(352, h2.getInt(4) - h1.getInt(4))
                            assertEquals(mediaId.toInt(), h1.getInt(8))
                            assertEquals(h1.getInt(8), h2.getInt(8))
                            assertEquals(20, sync.length)
                            val clock = ByteBuffer.wrap(sync.data)
                            assertEquals(0x90D4, clock.getShort(0).toInt() and 0xffff)
                            assertEquals(7, clock.getShort(2).toInt())
                            assertEquals(h1.getInt(4), clock.getInt(16))
                            assertEquals(12_000, clock.getInt(16) - clock.getInt(4))
                            assertNotEquals(0L, clock.getLong(8))
                            val shk = offered["shk"] as ByteArray
                            val decoded = decodeSamples(firstBytes, shk) + decodeSamples(secondBytes, shk)
                            assertArrayEquals(pcm, decoded)
                            assertEquals(1, events.count { event -> event.contains("first RTP") })
                        }
                        assertFalse(sender.sendPcm(ByteArray(4), 4))
                    }
                }
            }
        }
    }

    private fun checkOffer(offer: Map<*, *>) {
        fun value(name: String) = (offer[name] as Number).toLong()
        assertEquals(96L, value("type"))
        assertEquals(0x8000L, value("audioFormat"))
        assertEquals(48_000L, value("sr"))
        assertEquals(1L, value("ct"))
        assertEquals(352L, value("spf"))
        assertEquals(mediaId, value("streamConnectionID"))
        assertTrue(value("controlPort") in 1..65535L)
        assertTrue(value("latencyMin") in 1..value("latencyMax"))
        assertArrayEquals(key, offer["shk"] as ByteArray)
    }

    private fun decodeSamples(packet: ByteArray, key: ByteArray): ByteArray {
        assertEquals(12 + 1408 + 16 + 8, packet.size)
        val nonce = ByteArray(12)
        packet.copyInto(nonce, 4, packet.size - 8, packet.size)
        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
        cipher.updateAAD(packet, 4, 8)
        val pcm = ByteBuffer.wrap(cipher.doFinal(packet, 12, packet.size - 12 - 8))
        val native = ByteBuffer.allocate(pcm.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        while (pcm.hasRemaining()) native.putShort(pcm.short)
        return native.array()
    }

    @Test fun optionalRejectionOrCrossedPortsDoNotStartCapture() {
        val invalid = listOf(
            AirPlayRtspResponse(415, "unsupported", emptyMap(), ByteArray(0)),
            reply(7000, 0), reply(7000, 7001, type = 100), reply(7000, 7001, id = 10),
            reply(0x1_0000_1b58L, 7001), AirPlayRtspResponse(200, "OK", emptyMap(), ByteArray(0)),
        )
        for (response in invalid) {
            val messages = mutableListOf<String>()
            var port = 0
            val sender = AirPlayAudioSession.open(loopback, mediaId, key, {
                port = ((((it["streams"] as List<*>).single() as Map<*, *>)["controlPort"]) as Number).toInt()
                response
            }, messages::add)
            assertNull(sender)
            assertTrue(messages.single().contains("video only"))
            DatagramSocket(port).close() // Optional failure releases the advertised port.
        }
    }

    @Test fun lostOptionalControlRetriesNewVideoOnlySessionExactlyOnce() {
        val attempts = mutableListOf<Boolean>()
        val lifecycle = mutableListOf<String>()
        ServerSocket(0, 1, loopback).use { server ->
            AirPlayAudioSession.withVideoFallback(true, { lifecycle += "retire-control" }) { wantAudio ->
                attempts += wantAudio
                if (wantAudio) {
                    AirPlayRtspClient(Socket(loopback, server.localPort), "optional", "test", 250).use { rtsp ->
                        // A silent receiver has accepted the socket but never responds to optional SETUP.
                        server.accept().use {
                            rtsp.enableEncryption(key, key.reversedArray())
                            AirPlayAudioSession.open(loopback, mediaId, key, { rtsp.setupEncryptedAudio("test", it) }, {})
                        }
                    }
                } else {
                    lifecycle += "record-video-without-audio"
                }
            }
        }
        assertEquals(listOf(true, false), attempts)
        assertEquals(listOf("retire-control", "record-video-without-audio"), lifecycle)
        var resets = 0
        assertThrows(AirPlayAudioControlLost::class.java) {
            AirPlayAudioSession.withVideoFallback(true, { resets++ }) {
                throw AirPlayAudioControlLost(java.io.EOFException())
            }
        }
        assertEquals(1, resets)
    }

    @Test fun audioSetupRefusesToSendKeyOverPlaintextControl() {
        ServerSocket(0, 1, loopback).use { server ->
            AirPlayRtspClient(Socket(loopback, server.localPort), "session", "test").use { rtsp ->
                server.accept().use { receiver ->
                    assertThrows(IllegalStateException::class.java) { rtsp.setupEncryptedAudio("test", mapOf("shk" to key)) }
                    receiver.soTimeout = 75
                    assertThrows(SocketTimeoutException::class.java) { receiver.getInputStream().read() }
                }
            }
        }
    }

    private fun reply(data: Number, control: Number, type: Int = 96, id: Long = mediaId): AirPlayRtspResponse {
        val stream = mapOf("type" to type, "dataPort" to data, "controlPort" to control, "streamConnectionID" to id)
        return AirPlayRtspResponse(200, "OK", emptyMap(), BinaryPlist.encode(mapOf("streams" to listOf(stream))))
    }

    private fun next(socket: DatagramSocket): DatagramPacket = DatagramPacket(ByteArray(1600), 1600).also(socket::receive)
}
