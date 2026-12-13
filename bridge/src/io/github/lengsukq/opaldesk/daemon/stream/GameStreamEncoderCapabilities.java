package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionCapabilities;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources.VideoProfile;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;

/** Compatibility facade for API1. All hardware probing belongs to ProjectionEncoderCapabilities. */
public final class GameStreamEncoderCapabilities implements ProjectionCapabilities {
    private final ProjectionCapabilities delegate;
    private final GameStreamStreamConfig.Limits negotiation;

    public GameStreamEncoderCapabilities(ProjectionCapabilities delegate) {
        this.delegate = java.util.Objects.requireNonNull(delegate);
        negotiation = GameStreamStreamConfig.Limits.negotiation(delegate.maxBitrateKbps(), delegate.hevc());
    }
    static GameStreamEncoderCapabilities detect(){return new GameStreamEncoderCapabilities(ProjectionEncoderCapabilities.detect());}
    public boolean available(){return delegate.available();}
    public boolean supports(VideoProfile profile){return delegate.supports(profile);}
    public boolean supports(GameStreamStreamConfig config){
        return config!=null&&supports(new VideoProfile(config.width,config.height,config.fps,config.bitrateKbps,config.codec));
    }
    // Existing API1/2 Moonlight sessions build the SDP parser from these accessors.
    public int maxWidth() { return negotiation.maxWidth; }
    public int maxHeight() { return negotiation.maxHeight; }
    public int maxFps() { return negotiation.maxFps; }
    public int maxBitrateKbps(){return delegate.maxBitrateKbps();}
    public boolean hevc(){return delegate.hevc();}
    public int hevcPixels(){return delegate.hevcPixels();}
    public GameStreamStreamConfig.Limits limits() { return negotiation; }
    GameStreamStreamConfig.Limits displayLimits() {
        if (!available()) return GameStreamStreamConfig.Limits.p0();
        int fps = delegate instanceof ProjectionEncoderCapabilities
                ? ((ProjectionEncoderCapabilities) delegate).fpsAtMaxSize() : delegate.maxFps();
        return new GameStreamStreamConfig.Limits(delegate.maxWidth(), delegate.maxHeight(), fps, maxBitrateKbps(), hevc());
    }
    int codecSupport(){return 1|(hevc()?0x100:0);}
}
