<div align="center">

# Java Graphics Debugging Toolkit (`jgdt`)

**Zero-dependency Java 8+ bindings for graphics debugging and performance profiling tools**  
with transparent **Java 25+ Panama FFM** Multi-Release acceleration

[![CI](https://github.com/morphismx/jgdt/actions/workflows/ci.yml/badge.svg)](https://github.com/morphismx/jgdt/actions/workflows/ci.yml)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-8%2B%20%7C%20FFM%2025%2B-ED8B00?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![Zig](https://img.shields.io/badge/Zig-0.17.1-F7A41D?logo=zig&logoColor=white)](https://ziglang.org/)
![Platforms](https://img.shields.io/badge/Platforms-Windows%20%7C%20Linux%20%7C%20macOS%20(x86__64%2C%20aarch64)-lightgrey)

**Compatible with** · **LWJGL 2** · **LWJGL 3** · **JOGL** · **Vulkan / OpenGL / Direct3D** · **Custom Rendering Engines**

[Highlights](#highlights) ·
[Modules](#modules) ·
[Installation](#installation) ·
[Quick Start](#quick-start) ·
[Architecture](#architecture) ·
[Configuration](#configuration) ·
[Building & Samples](#building-from-source) ·
[Contributing](#contributing--community)

</div>

---

## Highlights

- **Zero Runtime Dependencies**: Every artifact compiles with `--release 8`, ships an `Automatic-Module-Name` for JPMS, and introduces zero transitive runtime dependencies.
- **Dual-Runtime Multi-Release JARs (JNI + Java 25 Panama FFM, plus Java 11 JFR)**: Java 8–24 runtimes invoke stack-buffered C11 JNI bindings, while JDK 25+ loads `META-INF/versions/25` classes using `SymbolLookup.libraryLookup` and `Linker.Option.critical(...)` downcalls — **zero JNI overhead on Java 25+**. Pure-Java `jgdt-jfr` ships a Java 8 no-op base with a live `META-INF/versions/11` `jdk.jfr` implementation. Inspect native FFM activation via `<Module>.isFfmActive()`.
- **Single-Source-of-Truth Codegen**: Each native module declares its transport boundary once in JGDT Binding Language (`modules/<mod>/bindings.jgdt`), from which `build-logic` generates the plain-C ABI header, C11 JNI forwarding shell, Java 8 JNI class, and Java 25 FFM class.
- **Lock-Safe Content-Hashed Extraction**: Bundled natives extract to `${java.io.tmpdir}/jgdt-<user>/<lib>-<sha256>/` with `.sha256` sidecar verification, atomic moves, and owner-only permissions — preventing Windows multi-process DLL locking and shared-`/tmp` collisions.
- **Graceful No-Op Degradation**: Missing tools or unsupported platforms never throw `UnsatisfiedLinkError`; entry points return safe no-op instances (`isAvailable() == false`).

---

## Modules

| Module | Artifact (`net.morphismmc.jgdt`) | Version Scheme | Upstream SDK | Target Platforms (`x86_64`, `aarch64`) | Packaging |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `bom` | `jgdt-bom` | `<version>` | — | All | Maven BOM (`java-platform`) |
| [renderdoc](modules/renderdoc/README.md) | `jgdt-renderdoc` | `<version>` | `renderdoc_app.h` (`1.0`–`1.7`) | Windows, Linux | Embedded MR-JAR |
| [tracy](modules/tracy/README.md) | `jgdt-tracy` | `0.15.0-<version>` | Tracy `v0.15.0` | Windows, Linux, macOS | MR-JAR + `natives-<os>-<arch>` |
| [nvtx](modules/nvtx/README.md) | `jgdt-nvtx` | `<version>` | NVIDIA NVTX3 `v3.7.0` | Windows, Linux | Embedded MR-JAR |
| [itt](modules/itt/README.md) | `jgdt-itt` | `<version>` | Intel `ittapi` `v3.28.4` | Windows, Linux, macOS | Embedded MR-JAR |
| [pix](modules/pix/README.md) | `jgdt-pix` | `<version>` | `WinPixEventRuntime` `1.0.240308001` | Windows | Embedded MR-JAR |
| [signpost](modules/signpost/README.md) | `jgdt-signpost` | `<version>` | Apple `os_signpost` (`libSystem`) | macOS | Embedded MR-JAR |
| [jfr](modules/jfr/README.md) | `jgdt-jfr` | `<version>` | `jdk.jfr` (`FlightRecorder`) | Pure Java 8+ (11+ active) | Pure Java MR-JAR |
| [aftermath](modules/aftermath/README.md) | `jgdt-aftermath` | `<version>` | NVIDIA Nsight Aftermath (clean-room C ABI) | Windows, Linux | Embedded MR-JAR |
| [profiler](modules/profiler/README.md) | `jgdt-profiler` | `<version>` | `ServiceLoader` facade + JVM telemetry | Pure Java 8+ (all) | Pure Java JAR |

---

## Installation

Artifacts are published to the MorphismMC Maven repository. Import `jgdt-bom` to align all module versions (including `jgdt-tracy`'s `0.15.0-<version>`):

```kotlin
repositories {
    maven("https://repo.morphismmc.net/releases")
}

dependencies {
    // {x-release-please-start-version}
    implementation(platform("net.morphismmc.jgdt:jgdt-bom:0.1.0"))
    // {x-release-please-end-version}

    implementation("net.morphismmc.jgdt:jgdt-renderdoc")
    implementation("net.morphismmc.jgdt:jgdt-nvtx")
    implementation("net.morphismmc.jgdt:jgdt-itt")
    implementation("net.morphismmc.jgdt:jgdt-pix")
    implementation("net.morphismmc.jgdt:jgdt-signpost")
    implementation("net.morphismmc.jgdt:jgdt-jfr")
    implementation("net.morphismmc.jgdt:jgdt-aftermath")

    // Optional unified facade (auto-discovers any jgdt backends on the runtime classpath)
    implementation("net.morphismmc.jgdt:jgdt-profiler")

    // Tracy ships native binaries in platform classifier JARs (version managed by jgdt-bom)
    implementation("net.morphismmc.jgdt:jgdt-tracy")
    runtimeOnly("net.morphismmc.jgdt:jgdt-tracy::natives-windows-x86_64")
}
```

Available classifiers for `jgdt-tracy`: `natives-windows-x86_64`, `natives-windows-aarch64`, `natives-linux-x86_64`, `natives-linux-aarch64`, `natives-macos-x86_64`, `natives-macos-aarch64`.

> [!TIP]
> On **JDK 24+**, pass `--enable-native-access=ALL-UNNAMED` (or your module name) to avoid restricted native-access warnings from JNI and Panama FFM.

---

## Quick Start

### 1. Frame Capture & Annotations with RenderDoc

Call `RenderDoc.attach()` (passive) or `RenderDoc.load()` (active discovery) **before** creating your OpenGL, Vulkan, or Direct3D device:

```java
// For Vulkan: activate the implicit layer before vkCreateInstance
RenderDoc.enableVulkanImplicitLayer();

RenderDoc rdoc = RenderDoc.load();
if (rdoc.isAvailable()) {
    rdoc.setCaptureFilePathTemplate("captures/frame");
    try (CaptureScope scope = rdoc.captureFrame()) {
        scope.setTitle("Main Scene Pass");
        renderFrame();
    }
    // RenderDoc 1.7.0+ object & command annotations
    rdoc.setGLObjectAnnotation(0L, 0x0DE1 /* GL_TEXTURE_2D */, texId, "material.albedo", "stone");
}
```

### 2. Unified Multi-Backend Profiling & JVM Telemetry

`jgdt-profiler` fans out zones, marks, plots, and thread names across every active `jgdt` backend discovered via `ServiceLoader` (`tracy`, `nvtx`, `itt`, `pix`, `signpost`, `jfr`), and optionally streams JVM heap, direct-buffer, GC, and thread metrics:

```java
Profiler.setThreadName("RenderThread");

ExecutorService workers = Executors.newFixedThreadPool(4);
Executor tracedWorkers = TracingExecutor.wrap(workers, "WorkerTask", 0xFFFFAA33);

try (JvmMetricsMonitor jvm = new JvmMetricsMonitor().start(250L)) {
    try (ProfileScope frame = Profiler.zone("RenderFrame", 0xFF33AAFF)) {
        tracedWorkers.execute(() -> updateSimulation());
        Profiler.plot("DrawCalls", 128L);
        renderFrame();
    }
    Profiler.frameMark();
}
```

See each module's README for backend-specific features such as Tracy zero-allocation raw zones, GPU contexts, and frame thumbnails, NVTX/ITT domains, PIX GPU/timing captures, macOS `os_signpost` Instruments intervals, `jdk.jfr` Flight Recorder events, or NVIDIA Nsight Aftermath GPU crash dumps.

---

## Architecture

Each native module splits its Java-facing wrapper from a plain-C/C++ core through a declarative JGDT Binding Language (JBL) specification (`modules/<mod>/bindings.jgdt`) that generates all four transport layers in lockstep:

```mermaid
flowchart LR
    Spec["bindings.jgdt (per-module JBL)"] --> Gen["GenerateBindingsTask"]
    Gen --> J8["*Natives.java (Java 8 JNI)"]
    Gen --> J25["*Natives.java (Java 25 Panama FFM)"]
    Gen --> JniC["jgdt_mod_jni.c (C11 JNI shell)"]
    Gen --> CAbi["jgdt_mod.h (Plain-C ABI)"]

    J8 -->|"JDK 8-24"| JniC
    JniC --> Core["Handwritten C/C++ Core (Zig 0.17.1)"]
    J25 -->|"JDK 25+ FFM downcalls"| Core
    CAbi -.->|"Included by"| JniC
    CAbi -.->|"Implements"| Core
```

- **Plain-C core**: Handwritten native code in `modules/<mod>/native/src/` has zero dependency on `<jni.h>` and exports `JGDT_EXPORT` symbols matching `jgdt_<mod>.h`.
- **Zero-copy / low-overhead marshalling**: `native/common/jgdt_jni.h` uses stack buffers for typical UTF-8/UTF-16/OS-path strings, while Java 25 FFM applies `Linker.Option.critical(false)` / `critical(true)` to non-blocking leaf functions.

---

## Configuration

### Runtime System Properties & Environment Variables

| Property | Env Fallback | Default | Description |
| :--- | :--- | :--- | :--- |
| `-Djgdt.jni.path.<lib>` | — | — | Override extracted binary path for a specific library (e.g. `jgdt.jni.path.jgdt_tracy`) |
| `-Djgdt.jni.path` | — | — | Global native library file or directory override across all modules |
| `-Djgdt.cache.dir` | — | `${java.io.tmpdir}/jgdt-<user>` | Native extraction cache root (useful if `/tmp` is mounted `noexec`) |
| `-Djgdt.renderdoc.path` | `JGDT_RENDERDOC_PATH`, `RENDERDOC_PATH` | OS discovery | Explicit path to `renderdoc.dll` / `librenderdoc.so` for `RenderDoc.load()` |
| `-Djgdt.nvtx.path` | `NVTX_INJECTION64_PATH` | — | Explicit NVTX injection library path |
| `-Djgdt.itt.path` | `INTEL_LIBITTNOTIFY64` | — | Explicit Intel ITT collector library path |
| `-Djgdt.pix.path` | `JGDT_PIX_PATH`, `PIX_PATH` | OS discovery | Explicit path to `WinPixEventRuntime.dll` or parent directory |
| `-Djgdt.signpost.subsystem` | — | `net.morphismmc.jgdt` | Subsystem passed to `os_log_create` for `Signpost.defaultLog()` |
| `-Djgdt.signpost.category` | — | `PointsOfInterest` | Category passed to `os_log_create` for `Signpost.defaultLog()` |
| `-Djgdt.aftermath.path` | `JGDT_AFTERMATH_PATH`, `AFTERMATH_PATH`, `NVSDK_AFTERMATH_DIR` | OS discovery | Explicit path to `GFSDK_Aftermath_Lib` binary or SDK directory |
| `-Djgdt.aftermath.apiVersion` | — | Auto-negotiated | Override `GFSDK_Aftermath_Version` enum value (e.g. `0x219`) |
| `-Djgdt.profiler.backends` | — | `auto` | Comma-separated backend filter: `auto`, `none`, or e.g. `tracy,nvtx,jfr` |

### Gradle Build Properties

| Property | Default | Description |
| :--- | :--- | :--- |
| `-Pjgdt.allTargets=true` | `false` | Cross-compile every target platform configured for each module |
| `-Pjgdt.targets=<csv>` | Host target | Compile a subset of targets (e.g. `windows-x86_64,linux-x86_64`) |
| `-Pjgdt.zigExecutable=<path>` | Auto-managed | Use a local Zig executable instead of auto-downloading Zig `0.17.1` |
| `-Pjgdt.testJavaVersion=<ver>` | Gradle JDK | Run tests on a specific JDK toolchain (e.g. `8` to verify the JNI path) |
| `-Pjgdt.sampleJavaHome=<path>` | Current JVM | Java 8 runtime path for `:samples:lwjgl2-opengl:run` |

---

## Building from Source

> [!NOTE]
> Building requires a **JDK 25** toolchain (for compiling `META-INF/versions/25` Panama FFM classes while targeting `--release 8` for main artifacts). Gradle automatically downloads, SHA-256 verifies, and caches **Zig `0.17.1`** for native cross-compilation.

```bash
# Build host platform natives and run all checks & tests
./gradlew build

# Cross-compile all targets across all modules
./gradlew build -Pjgdt.allTargets=true

# Verify the Java 8 JNI path (without Panama FFM)
./gradlew test -Pjgdt.testJavaVersion=8

# Publish all multi-target artifacts to the local Maven repository
./gradlew publishToMavenLocal -Pjgdt.allTargets=true
```

### Samples

See the [Samples Guide](samples/README.md) for full CLI flags, keyboard controls, and profiler attachment details:

- **`samples/lwjgl2-opengl`**: Java 8 + LWJGL `2.9.3` with explicit **OpenGL 3.2 Core Profile** (`new ContextAttribs(3, 2).withForwardCompatible(true).withProfileCore(true)`), required by RenderDoc on LWJGL 2:
  ```bash
  ./gradlew :samples:lwjgl2-opengl:run -Pjgdt.sampleJavaHome=/path/to/jdk8
  ```
- **`samples/lwjgl3-vulkan`**: LWJGL `3.3.6` demonstrating `RenderDoc.enableVulkanImplicitLayer()` and `Aftermath.load()` before `vkCreateInstance`, `RenderDoc.devicePointerFromVkInstance(...)`, multithreaded `Tracy` zones/plots/memory pools, `Nvtx` colored ranges, and `Jfr` events:
  ```bash
  ./gradlew :samples:lwjgl3-vulkan:run --args="--headless-verify"
  ```

---

## Contributing & Community

- [Contributing Guide](CONTRIBUTING.md) — toolchain setup, `bindings.jgdt` workflow, Spotless formatting, and release tagging
- [Binding Language Spec](docs/binding-language.md) — JGDT Binding Language (JBL) syntax, ABI mapping, and roadmap
- [Agent Guidelines](AGENTS.md) — repository invariants and conventions for AI coding agents
- [Security Policy](SECURITY.md) — supported versions, `NativeLoader` trust boundaries, and private vulnerability reporting
- [Changelog](CHANGELOG.md) — per-module release history

## License

Licensed under the [Apache License, Version 2.0](LICENSE). See [NOTICE](NOTICE) for upstream third-party SDK headers and licenses.
