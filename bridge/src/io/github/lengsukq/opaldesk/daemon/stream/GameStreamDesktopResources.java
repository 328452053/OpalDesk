package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.DaemonConfig;
import io.github.lengsukq.opaldesk.daemon.input.PerDisplayInputRouter;
import io.github.lengsukq.opaldesk.daemon.platform.AndroidServices;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources;
import io.github.lengsukq.opaldesk.daemon.sink.RemoteStreamSink;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;
import java.util.function.BooleanSupplier;

/** Binary compatibility adapter for installed, signed Moonlight API1 packages only. */
public final class GameStreamDesktopResources extends ProjectionDesktopResources {
    public static final class Geometry extends ProjectionResources.Geometry {
        // Preserve declared fields for existing DEX field references.
        public final int displayId,width,height,dpi,fps;
        public Geometry(int displayId,int width,int height,int dpi,int fps){
            super(displayId,width,height,dpi,fps);
            this.displayId=displayId;this.width=width;this.height=height;this.dpi=dpi;this.fps=fps;
        }
    }
    GameStreamDesktopResources(RemoteStreamServer server,AndroidServices services,
            DaemonConfig config,OpalCastStandaloneSessionHandler handler,PerDisplayInputRouter input,
            BooleanSupplier bridgeImeActive,long lease,long desktopToken,
            io.github.lengsukq.opaldesk.daemon.compositor.CompositorEngine compositor,
            io.github.lengsukq.opaldesk.daemon.input.InputBindingEngine bindings){
        super(server,services,config,handler,input,bridgeImeActive,lease,desktopToken,compositor,bindings);
    }
    @Override public Geometry geometry(){
        var g=super.geometry();
        return g==null?null:new Geometry(g.displayId,g.width,g.height,g.dpi,g.fps);
    }
    public synchronized boolean prepare(GameStreamStreamConfig requested,RemoteStreamSink.FrameListener listener){
        return requested!=null && prepareEncoder(new VideoProfile(requested.width,requested.height,requested.fps,requested.bitrateKbps,requested.codec),listener);
    }
}
