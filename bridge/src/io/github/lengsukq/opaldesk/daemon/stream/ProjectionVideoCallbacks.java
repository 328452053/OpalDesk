package io.github.lengsukq.opaldesk.daemon.stream;

import io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection.ProjectionResources;
import io.github.lengsukq.opaldesk.daemon.sink.RemoteStreamSink;
import java.util.Objects;
import java.util.function.Consumer;

/** Shared encoder callback boundary for built-in and independently loaded projection protocols.
 * Configuration mapping happens only on format changes. Frames keep the original pooled buffer,
 * valid byte count, timestamp and release callback. */
final class ProjectionVideoCallbacks {
    private ProjectionVideoCallbacks(){}
    static int codecFromWire(int codec){
        switch(codec){
            case OpalCastProtocol.VIDEO_CODEC_H264:return ProjectionResources.VideoProfile.H264;
            case OpalCastProtocol.VIDEO_CODEC_HEVC:return ProjectionResources.VideoProfile.HEVC;
            case OpalCastProtocol.VIDEO_CODEC_AV1:return ProjectionResources.VideoProfile.AV1;
            default:throw new IllegalArgumentException("Unsupported encoder format");
        }
    }
    static int codecToWire(int codec){
        switch(codec){
            case ProjectionResources.VideoProfile.H264:return OpalCastProtocol.VIDEO_CODEC_H264;
            case ProjectionResources.VideoProfile.HEVC:return OpalCastProtocol.VIDEO_CODEC_HEVC;
            case ProjectionResources.VideoProfile.AV1:return OpalCastProtocol.VIDEO_CODEC_AV1;
            default:throw new IllegalArgumentException("Unsupported projection codec");
        }
    }
    static OpalCastProtocol.VideoConfig wireFormat(ProjectionResources.VideoFormat cfg){
        return new OpalCastProtocol.VideoConfig(codecToWire(cfg.codec),cfg.width,cfg.height,cfg.dpi,cfg.rotation,cfg.fpsX100,cfg.displayMode,cfg.csdAnnexB);
    }
    static int flags(boolean key,boolean inline){
        return (key?OpalCastProtocol.FLAG_VIDEO_KEYFRAME:0)|(inline?OpalCastProtocol.FLAG_VIDEO_CONFIG_INLINE:0);
    }
    static RemoteStreamSink.FrameListener adapt(ProjectionResources.VideoListener listener){
        Objects.requireNonNull(listener);
        return new RemoteStreamSink.FrameListener(){
            public void onVideoConfig(OpalCastProtocol.VideoConfig cfg,long ts){
                listener.onVideoConfig(new ProjectionResources.VideoFormat(codecFromWire(cfg.codec),cfg.width,cfg.height,cfg.dpi,cfg.rotation,cfg.fpsX100,cfg.displayMode,cfg.csdAnnexB),ts);
            }
            public void onVideoFrame(byte[] data,int flags,long ts){onVideoFrame(data,data==null?0:data.length,flags,ts,null);}
            public void onVideoFrame(byte[] data,int length,int flags,long ts,Consumer<byte[]> release){
                listener.onVideoFrame(data,length,(flags&OpalCastProtocol.FLAG_VIDEO_KEYFRAME)!=0,
                        (flags&OpalCastProtocol.FLAG_VIDEO_CONFIG_INLINE)!=0,ts,release);
            }
            public void onEncoderError(String reason){listener.onEncoderError(reason);}
            public void onEncoderRuntimeError(String reason){listener.onEncoderRuntimeError(reason);}
            public void onFirstVideoFrame(){listener.onFirstVideoFrame();}
        };
    }
}
