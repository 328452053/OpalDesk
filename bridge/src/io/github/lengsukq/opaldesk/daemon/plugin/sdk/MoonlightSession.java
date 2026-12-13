package io.github.lengsukq.opaldesk.daemon.plugin.sdk;

import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import org.json.JSONObject;
import org.json.JSONException;

/** Plugin-owned session; host owns the exclusive display lease. */
public interface MoonlightSession extends io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionSession {
    String fingerprint();
    String open() throws Exception;
    boolean isPlaying();
    JSONObject stats() throws JSONException;
    boolean awaitDrained(long millis);
    GameStreamDesktopResources.Geometry geometry();
    @Override default io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources.Geometry projectionGeometry(){return geometry();}
    /** Only API1 callers need the legacy geometry snapshot. */
    interface V3 extends MoonlightSession {
        @Override io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources.Geometry projectionGeometry();
        @Override default GameStreamDesktopResources.Geometry geometry() {
            var g = projectionGeometry();
            return g == null ? null : new GameStreamDesktopResources.Geometry(g.displayId, g.width, g.height, g.dpi, g.fps);
        }
    }
    void syncAudioUids();
    @Override void close();
}
