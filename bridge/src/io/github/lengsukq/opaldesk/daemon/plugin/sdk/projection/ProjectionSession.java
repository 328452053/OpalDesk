package io.github.lengsukq.opaldesk.daemon.plugin.sdk.projection;

/** Protocol-owned session; transport is implementation-specific. Host manages admission and teardown. */
public interface ProjectionSession extends AutoCloseable {
    boolean isPlaying();
    ProjectionResources.Geometry projectionGeometry();
    boolean awaitDrained(long millis);
    void syncAudioUids();
    @Override void close();
}
