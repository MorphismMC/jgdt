package net.morphismmc.jgdt.tracy;

import java.util.Objects;

/**
 * Tracy GPU timeline context wrapper for custom OpenGL/Vulkan/Direct3D/Metal GPU timestamp integration.
 */
public final class TracyGpuContext {

    private final byte contextId;
    private final boolean available;

    TracyGpuContext(byte contextId, boolean available) {
        this.contextId = contextId;
        this.available = available;
    }

    public byte getContextId() {
        return contextId;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setName(String name) {
        if (available && name != null) {
            TracyNatives.nativeGpuContextName(contextId, name);
        }
    }

    public void zoneBegin(SourceLocation location, short queryId) {
        Objects.requireNonNull(location, "location");
        if (available && location.isValid()) {
            TracyNatives.nativeGpuZoneBegin(location.nativePointer(), queryId, contextId);
        }
    }

    /**
     * Begins a GPU zone only if {@code connectionId} is non-zero and matches the active capture
     * connection at native emission time.
     *
     * @return {@code true} if the begin event was emitted into that session; {@code false} otherwise
     */
    public boolean zoneBegin(SourceLocation location, short queryId, long connectionId) {
        Objects.requireNonNull(location, "location");
        if (!available || !location.isValid() || connectionId == 0L) {
            return false;
        }
        return TracyNatives.nativeGpuZoneBeginChecked(location.nativePointer(), queryId, contextId, connectionId);
    }

    public void zoneEnd(short queryId) {
        if (available) {
            TracyNatives.nativeGpuZoneEnd(queryId, contextId);
        }
    }

    /**
     * Ends a GPU zone only if {@code connectionId} is non-zero and matches the active capture
     * connection at native emission time.
     *
     * @return {@code true} if the end event was emitted into that session; {@code false} otherwise
     */
    public boolean zoneEnd(short queryId, long connectionId) {
        if (!available || connectionId == 0L) {
            return false;
        }
        return TracyNatives.nativeGpuZoneEndChecked(queryId, contextId, connectionId);
    }

    public void emitGpuTime(short queryId, long gpuTime) {
        if (available) {
            TracyNatives.nativeGpuTime(gpuTime, queryId, contextId);
        }
    }

    /**
     * Emits a GPU timestamp only if {@code connectionId} is non-zero and matches the active capture
     * connection at native emission time.
     *
     * @return {@code true} if the timestamp was emitted into that session; {@code false} otherwise
     */
    public boolean emitGpuTime(short queryId, long gpuTime, long connectionId) {
        if (!available || connectionId == 0L) {
            return false;
        }
        return TracyNatives.nativeGpuTimeChecked(gpuTime, queryId, contextId, connectionId);
    }

    public void calibrate(long gpuTime, long cpuDelta) {
        if (available) {
            TracyNatives.nativeGpuCalibration(gpuTime, cpuDelta, contextId);
        }
    }

    public void timeSync(long gpuTime) {
        if (available) {
            TracyNatives.nativeGpuTimeSync(gpuTime, contextId);
        }
    }
}
