package io.github.lengsukq.opaldesk.extensions.carplay

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.PluginSettings
import io.github.lengsukq.opaldesk.extensions.carplay.protocol.CarPlayHostMedia
import io.github.lengsukq.opaldesk.extensions.carplay.protocol.AirPlayPairVerify
import io.github.lengsukq.opaldesk.extensions.carplay.protocol.AirPlayRtspSession
import io.github.lengsukq.opaldesk.extensions.carplay.protocol.CarPlayHostBinding
import java.net.InetAddress
import java.net.InetSocketAddress
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionNetwork
import com.mcarplay.app.airplay.TimingServer
import java.security.PrivateKey
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier

/** Fixed experimental DEX entry. A host-issued media capability and pinned peer are mandatory. */
class CarPlayExtensionImpl : CarPlayExtension {
    override fun apiVersion()=2
    override fun beginBluetooth(socket:android.bluetooth.BluetoothSocket,selected:android.bluetooth.BluetoothDevice,initiator:Boolean,
        certificatePin:ByteArray,signatureAlgorithm:String,bluetoothMac:String,deviceName:String,
        onWifi:java.util.function.Consumer<com.mcarplay.app.iap2.Iap2SenderSession.WifiConfiguration>,
        onEndpoint:java.util.function.Consumer<com.mcarplay.app.iap2.Iap2SenderSession.CarPlayEndpoint>)=
        io.github.lengsukq.opaldesk.extensions.carplay.protocol.CarPlayBluetoothLink.begin(socket,selected,initiator,certificatePin,signatureAlgorithm,bluetoothMac,deviceName,onWifi,onEndpoint)
    override fun settings()=PluginSettings(listOf(PluginSettings.Option("status",PluginSettings.Kind.INFO,"实验功能","Experimental","尚未验证原厂车机","Head unit validation pending")))
    override fun open(resources:ProjectionResources,audioUids:Collection<Int>,network:ProjectionNetwork,peer:InetAddress,controlPort:Int,
        localId:ByteArray,localKey:PrivateKey,trustedPeerId:ByteArray,trustedPeerKey:ByteArray,
        authorized:BooleanSupplier,lifecycle:Executor):CarPlayExtension.Session {
        var rtsp:AirPlayRtspSession?=null
        val timing=TimingServer(socketFactory={network.openUdp()},peerAllowed={it==peer})
        val networkAlive=AtomicBoolean(network.isAvailable)
        // No ConnectivityManager binder call on encoder, PCM or HID callbacks.
        val permitted={authorized.asBoolean && networkAlive.get()}
        val watch=Executors.newSingleThreadScheduledExecutor { r -> Thread(r,"carplay-link-watch").apply{isDaemon=true} }
        try {
            check(permitted()){ "host authorization and selected network required" }
            require(controlPort in 1..65535 && !peer.isAnyLocalAddress && !peer.isMulticastAddress && peer!=network.localAddress())
            val control=network.openTcp()
            control.connect(InetSocketAddress(peer,controlPort),5000)
            rtsp=AirPlayRtspSession(control,5000)
            rtsp.verify(AirPlayPairVerify.Identity(localId,localKey),AirPlayPairVerify.TrustedPeer(trustedPeerId,trustedPeerKey))
            check(permitted()){ "host authorization revoked" }
            val host=CarPlayHostMedia(resources,BooleanSupplier(permitted),audioUids,lifecycle)
            val binding=CarPlayHostBinding(host,rtsp,{network.openTcp()},permitted,lifecycle){watch.shutdownNow();timing.stop();network.close()}
            watch.scheduleWithFixedDelay({
                try{if(!network.isAvailable||!authorized.asBoolean){networkAlive.set(false);binding.close()}}
                catch(_:RuntimeException){networkAlive.set(false);binding.close()}
            },1,1,TimeUnit.SECONDS)
            return object:CarPlayExtension.Session {
                override fun start(deviceId:String,wifiMac:String,name:String,bitrateKbps:Int):Boolean {
                    if(!permitted()||!timing.start()){binding.close();return false}
                    return binding.start(deviceId,wifiMac,name,timing.port,bitrateKbps).also{if(!it)binding.close()}
                }
                override fun startAudio(allowed:BooleanSupplier)=binding.startAudio({network.openUdp()},allowed::getAsBoolean)
                override fun touch(report:ByteArray,descriptor:ByteArray)=binding.touch(report,descriptor)
                override fun isPlaying()=binding.isPlaying()
                override fun projectionGeometry():ProjectionResources.Geometry?=if(binding.isPlaying())resources.geometry() else null
                override fun awaitDrained(millis:Long)=binding.awaitDrained(millis)
                override fun syncAudioUids(){} // This candidate receives a fixed, host-approved UID scope.
                override fun close()=binding.close()
            }
        }catch(e:Exception){try{rtsp?.close()}finally{watch.shutdownNow();timing.stop();network.close();lifecycle.execute{resources.close()}};throw e}
    }
}
