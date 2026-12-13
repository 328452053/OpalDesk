package io.github.lengsukq.opaldesk.extensions.carplay

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.hardware.usb.UsbAccessory
import android.net.Network
import android.os.ParcelFileDescriptor
import com.mcarplay.app.airplay.TimingServer
import com.mcarplay.app.iap2.Iap2SenderSession
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionConnector
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionConnector.State
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionPairStore
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionTransport
import io.github.lengsukq.opaldesk.extensions.carplay.protocol.*
import java.net.*
import java.security.SecureRandom
import java.util.*
import java.util.concurrent.*
import java.util.concurrent.atomic.*

/** Single-use phone entry. The system and the user select the link. Only a verified AirPlay
 * receiver on that link can trigger creation of the desktop. */
@SuppressLint("MissingPermission")
class CarPlayConnector : ProjectionConnector {
    private lateinit var context:Context
    private lateinit var host:ProjectionConnector.Host
    private lateinit var settings:Map<String,String>
    private lateinit var pairs:ProjectionPairStore
    private lateinit var identity:String
    private val workers = ScheduledThreadPoolExecutor(4)
    private val closed = AtomicBoolean()
    private val generation = AtomicLong()
    private val joining = AtomicBoolean()
    private val joined = AtomicBoolean()
    private val selected = AtomicBoolean()
    private val owned = CopyOnWriteArrayList<AutoCloseable>()
    private val code = CompletableFuture<CharArray>()
    @Volatile private var discovery: CarPlayDiscovery? = null
    private val devices = ConcurrentHashMap<String,BluetoothDevice>()
    private val invitationPort = CompletableFuture<Int>()
    @Volatile private var record = ""
    @Volatile private var streaming = false

    override fun apiVersion() = 3
    override fun initialize(context:Context, host:ProjectionConnector.Host, settings:Map<String,String>) {
        this.context = context
        this.host = host
        this.settings = settings
        pairs = ProjectionPairStore(context,"carplay")
        val prefs = context.getSharedPreferences("carplay-client",Context.MODE_PRIVATE)
        identity = prefs.getString("id",null) ?: run {
            val bytes = ByteArray(6).also(SecureRandom()::nextBytes)
            bytes[0] = ((bytes[0].toInt() and 252) or 2).toByte()
            val value = bytes.joinToString(":") { "%02X".format(Locale.ROOT,it.toInt() and 255) }
            check(prefs.edit().putString("id",value).commit())
            value
        }
    }
    private fun <T:AutoCloseable> own(item:T):T {
        owned.add(item)
        if (closed.get()) { item.close(); error("Session ended") }
        return item
    }
    private fun state(next:State, detail:String="", timeout:Long=0) {
        if (closed.get()) return
        val token = generation.incrementAndGet()
        host.state(next,detail)
        if (timeout > 0) workers.schedule({
            if (generation.get() == token) fail(if (detail == "USB") "usb_network" else "timeout_" + next.name)
        },timeout,TimeUnit.SECONDS)
    }
    private fun task(stage:String,work:()->Unit) {
        if (closed.get()) return
        try {
            workers.execute {
                if (closed.get()) return@execute
                try { work() }
                catch (_:Exception) { fail(stage) }
                catch (_:LinkageError) { fail("plugin_api") }
            }
        } catch (_:RejectedExecutionException) { fail(stage) }
    }
    override fun scan() = task("bluetooth") {
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        check(adapter.isEnabled)
        state(State.SCANNING,timeout=90)
        val zh = context.resources.configuration.locales[0].language == "zh"
        fun report(device: BluetoothDevice, bonded: Boolean) {
            if (selected.get() || closed.get() || (devices.size >= 128 && !devices.containsKey(device.address))) return
            val suffix = if (bonded) "" else if (zh) " · 请先在系统蓝牙配对" else " · Pair in Bluetooth settings"
            devices[device.address] = device
            host.device(device.address, (device.name ?: "CarPlay").take(48) + " · " + device.address.takeLast(5) + suffix)
        }
        val inquiry = own(CarPlayDiscovery(context, adapter, ::report))
        discovery = inquiry
        val searching = runCatching { inquiry.start() }.getOrDefault(false)
        adapter.bondedDevices.take(128).forEach { report(it, true) }
        if (!searching && devices.isEmpty()) fail("bond_required")
    }
    override fun remembered(id:String) = pairs.has(id)
    override fun forget(id:String) { if (!selected.get()) pairs.forget(id) }
    override fun select(id:String) = task("iap2") {
        if (!selected.compareAndSet(false,true)) return@task
        if (id.startsWith("usb/") && record == id) {
            joinWired(id.removePrefix("usb/"))
            return@task
        }
        discovery?.close()
        val device = checkNotNull(devices[id])
        if (device.bondState != BluetoothDevice.BOND_BONDED) { fail("bond_required"); return@task }
        val fingerprint = runCatching { AirPlayCredentials.fingerprint(settings["accessory_pin"].orEmpty()) }
            .getOrElse { fail("certificate_required"); return@task }
        record = id
        state(State.AUTHENTICATING,"iAP2",95)
        val socket = bluetooth(device)
        val link = own(CarPlayBluetoothLink.begin(socket,device,!pairs.has(id),fingerprint,
            settings["algorithm"] ?: "SHA256withECDSA",identity,"OpalDesk",::wifi,::endpoint))
        endpoint(link.endpoint())
        workers.scheduleWithFixedDelay({
            if (!closed.get() && !link.isAlive) fail("link_lost")
        },1,1,TimeUnit.SECONDS)
    }
    /** Some receivers call the phone's iAP2 service, others accept our outgoing connection.
     * Only a secure RFCOMM socket from the selected bonded device may win. */
    private fun bluetooth(device:BluetoothDevice):BluetoothSocket {
        val adapter = context.getSystemService(BluetoothManager::class.java).adapter
        val result = CompletableFuture<BluetoothSocket>()
        val incoming = runCatching { own(adapter.listenUsingRfcommWithServiceRecord("iAP2",
            UUID.fromString("00000000-deca-fade-deca-deafdecacafe"))) }.getOrNull()
        val capability = runCatching { own(adapter.listenUsingRfcommWithServiceRecord("CarPlay",
            UUID.fromString("2d8d2466-e14d-451c-88bc-7301abea291a"))) }.getOrNull()
        val outgoing = own(device.createRfcommSocketToServiceRecord(
            UUID.fromString("00000000-deca-fade-deca-deafdecacaff")))
        if (incoming != null) workers.execute {
            runCatching {
                while (!closed.get() && !result.isDone) {
                    val client = incoming.accept(20000)
                    if (client.remoteDevice == device && result.complete(own(client))) break
                    client.close()
                }
            }
        }
        workers.execute {
            runCatching {
                outgoing.connect()
                if (!result.complete(outgoing)) outgoing.close()
            }.onFailure { if (incoming == null) result.completeExceptionally(it) }
        }
        try {
            val connected = result.get(22,TimeUnit.SECONDS)
            if (connected !== outgoing) runCatching { outgoing.close() }
            return connected
        } finally {
            runCatching { incoming?.close() }
            runCatching { capability?.close() }
        }
    }

    private fun endpoint(endpoint:Iap2SenderSession.CarPlayEndpoint) {
        if (endpoint.airPlayPort in 1024..65535 && !endpoint.portIsFallback)
            invitationPort.complete(endpoint.airPlayPort)
        endpoint.accessoryWifiOrNull()?.let(::wifi)
    }
    private fun wifi(offer:Iap2SenderSession.WifiConfiguration) {
        if (closed.get() || !joining.compareAndSet(false,true)) return
        if (offer.ssid.isBlank() || offer.passphrase.length !in 8..63) { fail("wifi_offer"); return }
        state(State.JOINING,"Wi-Fi",60)
        host.joinWifi(offer.ssid,offer.passphrase,"",lease)
    }

    override fun usesWiredNetwork() = true
    override fun accepts(accessory:UsbAccessory) = false
    override fun connectUsb(accessory:UsbAccessory,device:ParcelFileDescriptor) { device.close(); fail("usb_network") }
    override fun wired() = task("usb_network") {
        val address = settings["wired_peer"].orEmpty().trim()
        if (address.isEmpty()) { fail("wired_address"); return@task }
        record = "usb/$address"
        if (pairs.has(record)) {
            state(State.SCANNING,timeout=60)
            host.device(record,"USB · $address")
        } else joinWired(address)
    }
    private fun joinWired(address:String) {
        state(State.JOINING,"USB",40)
        host.wiredNetwork(address,lease)
    }

    private val lease = object:ProjectionConnector.NetworkLease {
        override fun connected(transport:ProjectionTransport) = fail("network_required")
        override fun connectedOn(network:Network,transport:ProjectionTransport) {
            if (joined.compareAndSet(false,true)) task("airplay") { start(network,transport) }
        }
        override fun lost() = fail("network_lost")
    }
    override fun pair(pin:String) {
        if (pin.matches(Regex("[0-9]{4,16}"))) code.complete(pin.toCharArray())
    }

    private fun start(network:Network,transport:ProjectionTransport) {
        state(State.NEGOTIATING,"AirPlay",35)
        val invites = own(CarPlayInvite(context,network,transport))
        invites.start(identity)
        if (!invitationPort.isDone) invites.await()
        check(!closed.get())
        val port = invitationPort.getNow(0).takeIf { it != 0 } ?: invites.port ?: settings["airplay_port"]?.toIntOrNull() ?: 5000
        require(port in 1024..65535)
        val stored = pairs.read(record)
        val entered = if (stored == null) {
            state(State.PAIRING,"AirPlay",120)
            code.get(120,TimeUnit.SECONDS)
        } else null
        state(State.AUTHENTICATING,"AirPlay",35)
        val channel = own(AirPlayRtspSession(transport.connect(port),5000))
        val credentials = AirPlayCredentials.load(stored)
        val verified = credentials.verify(channel,identity,entered) { !closed.get() }
        try { if (stored == null) pairs.save(record,verified) } finally { verified.fill(0) }
        state(State.NEGOTIATING,"AirPlay",45)
        fun udp():DatagramSocket {
            val socket = own(DatagramSocket(null))
            network.bindSocket(socket)
            socket.bind(InetSocketAddress(transport.local(),0))
            return socket
        }
        val timing = TimingServer(socketFactory=::udp,peerAllowed={ it == transport.peer() })
        own(AutoCloseable { timing.stop() })
        check(timing.start())
        val desktop = own(RemoteDesktop(host))
        val cleanup = Executor { action -> Thread(action,"CarPlay-close").start() }
        val binding = own(CarPlayHostBinding(desktop,channel,{
            own(network.socketFactory.createSocket()).apply { bind(InetSocketAddress(transport.local(),0)) }
        },{ !closed.get() },cleanup) {
            if (!closed.get()) fail(if (streaming) "link_lost" else "airplay_media")
        })
        check(binding.start(identity,identity,"OpalDesk",timing.port,(settings["bitrate"]?.toInt() ?: 6)*1000))
        if (settings["audio"] != "false") binding.startAudio(::udp) { !closed.get() }
        check(binding.isPlaying())
        streaming = true
        state(State.STREAMING,"AirPlay")
    }
    private fun fail(reason:String) = finish(State.FAILED,reason)
    override fun close() = finish(State.CLOSED,"")
    private fun finish(result:State,detail:String) {
        if (!closed.compareAndSet(false,true)) return
        workers.shutdownNow()
        code.thenAccept { it.fill(0.toChar()) }
        code.cancel(false)
        if (::host.isInitialized) host.state(result,detail)
        Thread({
            owned.reversed().forEach { runCatching { it.close() } }
        },"CarPlay-release").start()
    }
}
