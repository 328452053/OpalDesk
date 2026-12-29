package io.github.lengsukq.opaldesk.extensions.airplay

import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException

internal enum class AirPlayPcmFormat(val rate: Int, val mask: Int) {
    NATIVE(48_000, 1 shl 15), CD(44_100, 1 shl 11);
    val latencyFrames get() = rate / 4
}

/** Only used when an optional SETUP has potentially desynchronized the shared RTSP stream. */
internal class AirPlayAudioControlLost(cause: IOException) : IOException("optional audio control lost", cause)

/** AirPlay 2 real-time (type 96) audio is a separate optional stream, not CarPlay main audio. */
internal object AirPlayAudioSession {
    const val STREAM_TYPE = 96
    const val FRAMES_PER_PACKET = 352

    fun withVideoFallback(audioEnabled: Boolean, releaseUnrecorded: () -> Unit, start: (Boolean) -> Unit) {
        try {
            start(audioEnabled)
        } catch (lost: AirPlayAudioControlLost) {
            if (!audioEnabled) throw lost
            releaseUnrecorded()
            // A delayed SETUP response must never be mistaken for a RECORD response.
            // The normal pairing flow is retained on the new connection; no plaintext/downgrade.
            start(false)
        }
    }

    fun newStreamId(videoId: Long): Long {
        val random = java.security.SecureRandom()
        var id: Long
        do {
            id = random.nextInt().toLong() and 0xffff_ffffL
        } while (id == 0L || id == (videoId and 0xffff_ffffL))
        return id
    }

    fun open(peer: InetAddress, id: Long, key: ByteArray,
             setup: (Map<String, Any?>) -> AirPlayRtspResponse, report: (String) -> Unit,
             supported: Long? = null): AirPlayAudioSender? {
        require(id in 1L..0xffff_ffffL && key.size == 32)
        val formats = AirPlayPcmFormat.entries.filter { supported == null || (supported and it.mask.toLong()) != 0L }
        if (formats.isEmpty()) {
            report("audio unavailable: no compatible realtime stereo PCM; video only")
            return null
        }
        val control = try {
            DatagramSocket(0)
        } catch (_: SocketException) {
            report("audio unavailable: local control socket; video only")
            return null
        }
        var transferred = false
        try {
            for (format in formats) {
                val stream = descriptor(id, key, control.localPort, format)
                // RTSP I/O errors on the shared control socket are not optional rejection responses.
                val response = try {
                    setup(mapOf("streams" to listOf(stream)))
                } catch (error: IOException) {
                    throw AirPlayAudioControlLost(error)
                }
                if (response.statusCode in setOf(400, 406, 415, 451, 461) && format != formats.last()) continue
                val ports = if (response.statusCode in 200..299) ports(response.body, id) else null
                if (ports == null) {
                    report("audio unavailable: SETUP status=${response.statusCode} validPorts=false; video only")
                    return null
                }
                val sender = try {
                    AirPlayAudioSender(peer, ports.first, ports.second, control, key, report, format, id.toInt())
                } catch (_: SocketException) {
                    report("audio unavailable: local media socket; video only")
                    return null
                }
                transferred = true
                report("audio negotiated: realtime PCM ${format.rate}/16/2")
                return sender
            }
            return null
        } finally {
            if (!transferred) control.close()
        }
    }

    private fun descriptor(id: Long, key: ByteArray, control: Int, format: AirPlayPcmFormat) = mapOf(
        "type" to STREAM_TYPE, "streamConnectionID" to id, "controlPort" to control,
        "audioMode" to "default", "isMedia" to true, "supportsDynamicStreamID" to false,
        "audioFormat" to format.mask, "ct" to 1, "sr" to format.rate,
        "spf" to FRAMES_PER_PACKET, "latencyMin" to format.latencyFrames,
        "latencyMax" to format.rate * 2, "shk" to key,
    )

    private fun ports(data: ByteArray, offeredId: Long): Pair<Int, Int>? {
        val root = runCatching { BinaryPlist.decode(data) as? Map<*, *> }.getOrNull() ?: return null
        val streams = root["streams"] as? List<*> ?: return null
        for (entry in streams.filterIsInstance<Map<*, *>>()) {
            if ((entry["type"] as? Number)?.toLong() != STREAM_TYPE.toLong()) continue
            if ("streamConnectionID" in entry && (entry["streamConnectionID"] as? Number)?.toLong() != offeredId) continue
            val mediaPort = port(entry["dataPort"]) ?: continue
            val controlPort = port(entry["controlPort"]) ?: continue
            return mediaPort to controlPort
        }
        return null
    }

    private fun port(item: Any?): Int? = (item as? Number)?.toLong()?.takeIf { it in 1..65535 }?.toInt()
}
