package net.morphismmc.jgdt.tracy;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Java 8+ facade for the Tracy Profiler ({@code TracyC.h}).
 *
 * <p>Automatically caches {@link SourceLocation} and interned string handles to minimize
 * per-frame overhead, and degrades safely to no-op if native binaries are missing.</p>
 *
 * <p>Note: both caches are unbounded and backed by native allocations that live for the
 * lifetime of the class (Tracy source locations and interned strings are resident by
 * design). Using dynamic, high-cardinality names or source locations will grow memory
 * without bound — prefer stable identifier strings for hot paths.</p>
 */
public final class Tracy {

    private static final ConcurrentHashMap<SourceLocationKey, SourceLocation> SRCLOC_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> INTERNED_STRINGS = new ConcurrentHashMap<String, Long>();
    private static final AtomicInteger NEXT_GPU_CONTEXT_ID = new AtomicInteger(0);
    private static final ThreadLocal<long[]> ZONE_CTX_SCRATCH = new ThreadLocal<long[]>() {
        @Override
        protected long[] initialValue() {
            return new long[2];
        }
    };

    private Tracy() {}

    public static boolean isAvailable() {
        return TracyNatives.ensureLoaded();
    }

    public static boolean isFfmActive() {
        return TracyNatives.ensureLoaded() && TracyNatives.isFfmActive();
    }

    public static boolean isConnected() {
        return TracyNatives.ensureLoaded() && TracyNatives.nativeIsConnected();
    }

    /**
     * Returns the active capture connection identity, or {@code 0L} while disconnected or unavailable.
     *
     * <p>Each on-demand Tracy session produces a distinct non-zero identity. Treat the returned
     * {@code long} as an opaque unsigned 64-bit identifier and compare with {@code ==}/{@code !=}
     * against {@code 0L} or a previously captured value (never with signed ordering).</p>
     *
     * <p>Asynchronous producers such as GPU timestamp queries must record a non-zero identity at
     * submission and use the session-guarded {@link TracyGpuContext} methods (or discard results
     * whenever the identity changes) so stale query data is never emitted into a newer session.</p>
     */
    public static long connectionId() {
        return TracyNatives.ensureLoaded() ? TracyNatives.nativeConnectionId() : 0L;
    }

    public static long getTime() {
        return TracyNatives.ensureLoaded() ? TracyNatives.nativeGetTime() : 0L;
    }

    private static long internString(String value) {
        Objects.requireNonNull(value, "value");
        Long cached = INTERNED_STRINGS.get(value);
        if (cached != null) {
            return cached.longValue();
        }
        if (!TracyNatives.ensureLoaded()) {
            return 0L;
        }
        return INTERNED_STRINGS
                .computeIfAbsent(value, s -> Long.valueOf(TracyNatives.nativeInternString(s)))
                .longValue();
    }

    public static SourceLocation sourceLocation(String name) {
        return sourceLocation(name, name, "<java>", 0, 0);
    }

    public static SourceLocation sourceLocation(String name, int rgbColor) {
        return sourceLocation(name, name, "<java>", 0, rgbColor);
    }

    public static SourceLocation sourceLocation(String name, String function, String file, int line, int rgbColor) {
        final String safeName = name != null ? name : "";
        final String safeFunc = function != null ? function : safeName;
        final String safeFile = file != null ? file : "<java>";
        SourceLocationKey key = new SourceLocationKey(safeName, safeFunc, safeFile, line, rgbColor);
        SourceLocation cached = SRCLOC_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        if (!TracyNatives.ensureLoaded()) {
            return new SourceLocation(safeName, safeFunc, safeFile, line, rgbColor, 0L);
        }
        return SRCLOC_CACHE.computeIfAbsent(key, new Function<SourceLocationKey, SourceLocation>() {
            @Override
            public SourceLocation apply(SourceLocationKey k) {
                long ptr = TracyNatives.nativeAllocSourceLocation(
                        k.name.isEmpty() ? null : k.name, k.function, k.file, k.line, k.color);
                return new SourceLocation(k.name, k.function, k.file, k.line, k.color, ptr);
            }
        });
    }

    public static ZoneScope zone(String name) {
        return zone(sourceLocation(name), true);
    }

    public static ZoneScope zone(String name, int rgbColor) {
        return zone(sourceLocation(name, rgbColor), true);
    }

    public static ZoneScope zone(SourceLocation location) {
        return zone(location, true);
    }

    public static ZoneScope zone(SourceLocation location, boolean active) {
        Objects.requireNonNull(location, "location");
        if (!active || !location.isValid() || !TracyNatives.ensureLoaded()) {
            return ZoneScope.NO_OP;
        }
        long[] out = ZONE_CTX_SCRATCH.get();
        TracyNatives.nativeZoneBegin(location.nativePointer(), true, out);
        int id = (int) (out[0] >>> 32);
        boolean ctxActive = (out[0] & 1L) != 0L;
        if (!ctxActive) {
            return ZoneScope.NO_OP;
        }
        return new ZoneScope(id, true, out[1]);
    }

    /**
     * Zero-allocation raw zone begin returning an opaque token for {@link #zoneEndRaw(long)}.
     */
    public static long zoneBeginRaw(SourceLocation location) {
        Objects.requireNonNull(location, "location");
        if (!location.isValid() || !TracyNatives.ensureLoaded()) {
            return 0L;
        }
        return TracyNatives.nativeZoneBeginRaw(location.nativePointer());
    }

    /**
     * Ends a raw zone started by {@link #zoneBeginRaw(SourceLocation)}.
     */
    public static void zoneEndRaw(long token) {
        if (token != 0L && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeZoneEndRaw(token);
        }
    }

    public static TracyPlot createPlot(String name) {
        Objects.requireNonNull(name, "name");
        return new TracyPlot(name, internString(name));
    }

    public static TracyPlot createPlot(String name, PlotFormat format, boolean step, boolean fill, int rgbColor) {
        TracyPlot plot = createPlot(name);
        plot.configure(format, step, fill, rgbColor);
        return plot;
    }

    public static TracyMemoryPool createMemoryPool(String name) {
        Objects.requireNonNull(name, "name");
        return new TracyMemoryPool(name, internString(name));
    }

    public static TracyFrameMark createFrameMark(String name) {
        Objects.requireNonNull(name, "name");
        return new TracyFrameMark(name, internString(name));
    }

    public static void frameMark() {
        if (TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFrameMarkPtr(0L);
        }
    }

    public static void frameMark(String name) {
        if (TracyNatives.ensureLoaded()) {
            if (name == null) {
                TracyNatives.nativeFrameMarkPtr(0L);
            } else {
                TracyNatives.nativeFrameMarkPtr(internString(name));
            }
        }
    }

    public static void frameMarkStart(String name) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFrameMarkStartPtr(internString(name));
        }
    }

    public static void frameMarkEnd(String name) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFrameMarkEndPtr(internString(name));
        }
    }

    public static void frameImage(ByteBuffer rgbaDirectBuffer, int width, int height, int offset, boolean flip) {
        Objects.requireNonNull(rgbaDirectBuffer, "rgbaDirectBuffer");
        validateFrameImageDims(width, height);
        if (!rgbaDirectBuffer.isDirect()) {
            throw new IllegalArgumentException("rgbaDirectBuffer must be a direct ByteBuffer");
        }
        if (rgbaDirectBuffer.capacity() < (long) width * (long) height * 4L) {
            throw new IllegalArgumentException("rgbaDirectBuffer capacity is smaller than width * height * 4");
        }
        if (TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFrameImageBuffer(rgbaDirectBuffer, width, height, offset, flip);
        }
    }

    public static void frameImage(byte[] rgbaBytes, int width, int height, int offset, boolean flip) {
        Objects.requireNonNull(rgbaBytes, "rgbaBytes");
        validateFrameImageDims(width, height);
        if (rgbaBytes.length < (long) width * (long) height * 4L) {
            throw new IllegalArgumentException("rgbaBytes length is smaller than width * height * 4");
        }
        if (TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFrameImageBytes(rgbaBytes, width, height, offset, flip);
        }
    }

    public static void frameImage(long rgbaAddress, int width, int height, int offset, boolean flip) {
        validateFrameImageDims(width, height);
        if (rgbaAddress != 0L && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFrameImagePtr(rgbaAddress, width, height, offset, flip);
        }
    }

    private static void validateFrameImageDims(int width, int height) {
        if (width <= 0 || height <= 0 || width > 65535 || height > 65535) {
            throw new IllegalArgumentException("Invalid frame image dimensions: " + width + "x" + height);
        }
        if ((width & 3) != 0 || (height & 3) != 0) {
            throw new IllegalArgumentException(
                    "Tracy frameImage width and height must be multiples of 4, got " + width + "x" + height);
        }
    }

    public static void plot(String name, double value) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativePlotDoublePtr(internString(name), value);
        }
    }

    public static void plot(String name, float value) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativePlotFloatPtr(internString(name), value);
        }
    }

    public static void plot(String name, long value) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativePlotLongPtr(internString(name), value);
        }
    }

    public static void plotConfig(String name, PlotFormat format, boolean step, boolean fill, int rgbColor) {
        Objects.requireNonNull(format, "format");
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativePlotConfigPtr(internString(name), format.nativeValue(), step, fill, rgbColor);
        }
    }

    public static void message(String text) {
        message(MessageSeverity.INFO, text, 0);
    }

    public static void message(String text, int rgbColor) {
        message(MessageSeverity.INFO, text, rgbColor);
    }

    public static void message(MessageSeverity severity, String text) {
        message(severity, text, 0);
    }

    public static void message(MessageSeverity severity, String text, int rgbColor) {
        Objects.requireNonNull(severity, "severity");
        if (text != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeMessageSeverity(severity.nativeValue(), text, rgbColor);
        }
    }

    public static void appInfo(String text) {
        if (text != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeAppInfo(text);
        }
    }

    public static void setThreadName(String name) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeSetThreadName(name);
        }
    }

    public static void fiberEnter(String name) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFiberEnter(name);
        }
    }

    public static void fiberLeave() {
        if (TracyNatives.ensureLoaded()) {
            TracyNatives.nativeFiberLeave();
        }
    }

    public static void memoryAlloc(long ptr, long size) {
        if (ptr != 0L && size >= 0L && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeMemoryAlloc(ptr, size);
        }
    }

    public static void memoryFree(long ptr) {
        if (ptr != 0L && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeMemoryFree(ptr);
        }
    }

    public static void memoryAllocNamed(long ptr, long size, String name) {
        if (ptr != 0L && size >= 0L && name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeMemoryAllocNamedPtr(ptr, size, internString(name));
        }
    }

    public static void memoryFreeNamed(long ptr, String name) {
        if (ptr != 0L && name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeMemoryFreeNamedPtr(ptr, internString(name));
        }
    }

    public static void memoryDiscard(String name) {
        if (name != null && TracyNatives.ensureLoaded()) {
            TracyNatives.nativeMemoryDiscardPtr(internString(name));
        }
    }

    public static TracyLock createLock(String name) {
        SourceLocation loc = sourceLocation(name, name, "<java-lock>", 0, 0);
        if (!loc.isValid() || !TracyNatives.ensureLoaded()) {
            return new TracyLock(0L);
        }
        return new TracyLock(TracyNatives.nativeLockAnnounce(loc.nativePointer()));
    }

    public static TracySharedLock createSharedLock(String name) {
        SourceLocation loc = sourceLocation(name, name, "<java-rwlock>", 0, 0);
        if (!loc.isValid() || !TracyNatives.ensureLoaded()) {
            return new TracySharedLock(0L);
        }
        return new TracySharedLock(TracyNatives.nativeSharedLockAnnounce(loc.nativePointer()));
    }

    public static TracyGpuContext createGpuContext(GpuContextType type, long gpuTime, float period) {
        return createGpuContext(type, gpuTime, period, (byte) 0);
    }

    public static TracyGpuContext createGpuContext(GpuContextType type, long gpuTime, float period, byte flags) {
        Objects.requireNonNull(type, "type");
        if (!TracyNatives.ensureLoaded()) {
            return new TracyGpuContext((byte) 0, false);
        }
        int id;
        while (true) {
            id = NEXT_GPU_CONTEXT_ID.get();
            if (id >= 255) {
                return new TracyGpuContext((byte) 0, false);
            }
            if (NEXT_GPU_CONTEXT_ID.compareAndSet(id, id + 1)) {
                break;
            }
        }
        byte ctxId = (byte) id;
        TracyNatives.nativeGpuNewContext(gpuTime, period, ctxId, flags, type.nativeValue());
        return new TracyGpuContext(ctxId, true);
    }

    private static final class SourceLocationKey {
        final String name;
        final String function;
        final String file;
        final int line;
        final int color;

        SourceLocationKey(String name, String function, String file, int line, int color) {
            this.name = name;
            this.function = function;
            this.file = file;
            this.line = line;
            this.color = color;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof SourceLocationKey)) return false;
            SourceLocationKey other = (SourceLocationKey) obj;
            return line == other.line
                    && color == other.color
                    && name.equals(other.name)
                    && function.equals(other.function)
                    && file.equals(other.file);
        }

        @Override
        public int hashCode() {
            int r = name.hashCode();
            r = 31 * r + function.hashCode();
            r = 31 * r + file.hashCode();
            r = 31 * r + Integer.hashCode(line);
            r = 31 * r + Integer.hashCode(color);
            return r;
        }
    }
}
