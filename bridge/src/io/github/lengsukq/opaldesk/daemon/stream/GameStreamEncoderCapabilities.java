package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionCapabilities;
import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources.VideoProfile;
import io.github.lengsukq.opaldesk.daemon.stream.gamestream.GameStreamStreamConfig;

/** Compatibility facade for API1. All hardware probing belongs to ProjectionEncoderCapabilities. */
public final class GameStreamEncoderCapabilities implements ProjectionCapabilities {
    private final ProjectionCapabilities delegate;
    public GameStreamEncoderCapabilities(ProjectionCapabilities delegate){this.delegate=java.util.Objects.requireNonNull(delegate);}
    static GameStreamEncoderCapabilities detect(){return new GameStreamEncoderCapabilities(ProjectionEncoderCapabilities.detect());}
    public boolean available(){return delegate.available();}
    public boolean supports(VideoProfile profile){return delegate.supports(profile);}
    public boolean supports(GameStreamStreamConfig config){
        return config!=null&&supports(new VideoProfile(config.width,config.height,config.fps,config.bitrateKbps,config.codec));
    }
    public int maxWidth(){return delegate.maxWidth();}
    public int maxHeight(){return delegate.maxHeight();}
    public int maxFps(){return delegate.maxFps();}
    public int maxBitrateKbps(){return delegate.maxBitrateKbps();}
    public boolean hevc(){return delegate.hevc();}
    public int hevcPixels(){return delegate.hevcPixels();}
    public GameStreamStreamConfig.Limits limits(){return new GameStreamStreamConfig.Limits(maxWidth(),maxHeight(),maxFps(),maxBitrateKbps(),hevc());}
    int codecSupport(){return 1|(hevc()?0x100:0);}
}
