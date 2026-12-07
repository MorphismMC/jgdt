# jgdt-tracy

Zero-dependency Java 8+ bindings for the [Tracy Profiler](https://github.com/wolfpld/tracy) (`v0.15.0`), with Java 25+ Panama FFM Multi-Release acceleration and automatic `ServiceLoader` integration for `jgdt-profiler`.

| Property | Value |
| :--- | :--- |
| **Maven Coordinate** | `net.morphismmc.jgdt:jgdt-tracy:0.15.0-0.1.0` |
| **Target Platforms** | Windows, Linux, macOS (`x86_64`, `aarch64`) |
| **Packaging** | Multi-Release JAR + `natives-<os>-<arch>` classifier JARs |
| **Automatic Module Name** | `net.morphismmc.jgdt.tracy` |

## Gradle Dependency

```kotlin
dependencies {
    implementation("net.morphismmc.jgdt:jgdt-tracy:0.15.0-0.1.0")
    // Pick the classifier matching your target runtime(s):
    runtimeOnly("net.morphismmc.jgdt:jgdt-tracy:0.15.0-0.1.0:natives-windows-x86_64")
}
```

Supported native classifiers: `natives-windows-x86_64`, `natives-windows-aarch64`, `natives-linux-x86_64`, `natives-linux-aarch64`, `natives-macos-x86_64`, `natives-macos-aarch64`.

## Core API Overview

| Type / Method | Purpose |
| :--- | :--- |
| `Tracy.zone(...)` / `ZoneScope` | Scoped CPU zones with dynamic `text(...)`, `name(...)`, `color(...)`, and `value(...)` |
| `Tracy.zoneBeginRaw(SourceLocation)` / `zoneEndRaw(long)` | Zero-allocation hot-path CPU zones backed by cached `SourceLocation` handles |
| `TracyPlot` (`Tracy.createPlot(...)`) | Pre-interned plot handles (`long`, `float`, `double`) and `PlotFormat` configuration |
| `TracyMemoryPool` (`Tracy.createMemoryPool(...)`) | Pre-interned named memory pool `alloc`, `free`, and `discard` tracking |
| `TracyFrameMark` (`Tracy.createFrameMark(...)`) | Continuous `frameMark()` and discontinuous `start()` / `end()` / `scope()` frame boundaries |
| `Tracy.frameImage(...)` | Capture RGBA frame thumbnails from a direct `ByteBuffer`, `byte[]`, or native address |
| `TracyLock` / `TracySharedLock` | Lock and read/write lock contention tracking (`AutoCloseable` scopes) |
| `TracyGpuContext` (`Tracy.createGpuContext(...)`) | Custom OpenGL / Vulkan / Direct3D / Metal GPU timeline zones, session-guarded `zoneBegin` / `zoneEnd` / `emitGpuTime`, and clock calibration |
| `Tracy.connectionId()` | Active on-demand capture session identity (`0L` when disconnected/unavailable) |
| `Tracy.message(...)` / `fiberEnter` / `setThreadName` | Severity-tagged logs (`MessageSeverity`), fiber switching, and thread naming |

## Usage

```java
Tracy.setThreadName("RenderThread");

TracyPlot drawCalls = Tracy.createPlot("DrawCalls", PlotFormat.NUMBER, true, false, 0x33AAFF);
TracyMemoryPool stagingPool = Tracy.createMemoryPool("VkStaging");
SourceLocation frameLoc = Tracy.sourceLocation("RenderFrame", "render", "Renderer.java", 42, 0x33AAFF);

try (ZoneScope zone = Tracy.zone(frameLoc)) {
    zone.text("pass=opaque");
    drawCalls.set(128L);

    long token = Tracy.zoneBeginRaw(frameLoc);
    try {
        renderOpaque();
    } finally {
        Tracy.zoneEndRaw(token);
    }
}
Tracy.frameMark();
```

## Configuration & Notes

- **Unified Facade**: Ships `META-INF/services/net.morphismmc.jgdt.profiler.ProfilerBackend`, automatically discovered when `jgdt-profiler` is on the classpath.
- **Frame Images**: `Tracy.frameImage(...)` requires `width` and `height` to be positive multiples of `4` (`<= 65535`).
- **On-Demand Reconnect Safety**: `Tracy.connectionId()` returns `0L` when disconnected or unavailable and a distinct non-zero unsigned 64-bit identity per session (compare with `==`/`!=`). Asynchronous GPU query pipelines should capture `Tracy.connectionId()` before recording queries, pass it to the session-guarded `TracyGpuContext.zoneBegin(..., connectionId)`, `zoneEnd(..., connectionId)`, and `emitGpuTime(..., connectionId)` overloads, and discard/recycle query resources whenever any guarded call returns `false`.
- **JNI Override**: Set `-Djgdt.jni.path.jgdt_tracy=<path>` or `-Djgdt.jni.path=<path>` to load a custom `jgdt_tracy` shared library.

> [!NOTE]
> `Tracy.sourceLocation(...)` and interned string handles (`TracyPlot`, `TracyMemoryPool`, `TracyFrameMark`) are resident for the lifetime of the process by Tracy's design. Always use stable, low-cardinality names on hot paths.
