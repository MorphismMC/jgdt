# Changelog

All notable changes to **jgdt** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this repository uses unified [Semantic Versioning](https://semver.org/spec/v2.0.0.html) managed by Release Please (`v<version>`), aligned through `jgdt-bom` (`jgdt-tracy` prefixes its upstream Tracy client version as `0.15.0-<version>`).

## 0.1.0 (2026-12-07)


### Features

* **bindings:** generate JNI/FFM bindings and harden native lifecycle ([7a88351](https://github.com/MorphismMC/jgdt/commit/7a8835140ffff5af2bef148f1a637c8af56218ef))
* **modules:** add signpost, jfr, and aftermath modules ([0eff69a](https://github.com/MorphismMC/jgdt/commit/0eff69a9efa524e5fad7176650a857cd7eb1906d))
* **release:** add jgdt-bom, unified versioning, and Release Please publishing ([cc52cee](https://github.com/MorphismMC/jgdt/commit/cc52cee6f9d28e47a86d166dc3b1cd45cd284ee5))


### Bug Fixes

* **tracy:** expose connectionId and session-guarded GPU APIs ([0170030](https://github.com/MorphismMC/jgdt/commit/0170030188bbce094c9818e0a0ce36952bc3b347))

## [0.1.0] / tracy [0.15.0-0.1.0] (Unreleased)

### Added

- **Core Architecture**:
  - Declarative single-source-of-truth bindings generator (`BindingSpecs` / `GenerateBindingsTask`) emitting synchronized plain-C ABI headers, stack-buffered C11 JNI forwarding shells, Java 8 JNI classes, and Java 25+ Panama FFM (`META-INF/versions/25`) Multi-Release classes.
  - Multi-Release JAR support (`JgdtJavaLibraryPlugin`) compiling `--release 11` (`META-INF/versions/11`) and `--release 25` (`META-INF/versions/25`) layers alongside `--release 8` base artifacts.
  - Lock-safe, content-hashed `NativeLoader` with `.sha256` sidecar verification, `NOFOLLOW_LINKS` checks, owner-only permissions, and `-Djgdt.cache.dir` / `-Djgdt.jni.path` overrides.
  - Reproducible cross-compilation across Windows, Linux, and macOS (`x86_64`, `aarch64`) using auto-cached, SHA-256-verified Zig `0.17.1`.
- **`jgdt-renderdoc` (`0.1.0`)**: Java 8+ bindings for the RenderDoc In-Application API (`renderdoc_app.h` 1.0–1.7), including passive `attach()`, active `load()`, Vulkan implicit layer activation, `VkInstance` device-pointer extraction, `CaptureScope`, capture/overlay configuration, Replay UI launch/show, and RenderDoc 1.7.0 object/GL/command annotations.
- **`jgdt-tracy` (`0.15.0-0.1.0`)**: Java 8+ bindings for Tracy `v0.15.0`, including `ZoneScope`, zero-allocation `zoneBeginRaw`/`zoneEndRaw`, cached `SourceLocation`, pre-interned `TracyPlot`/`TracyMemoryPool`/`TracyFrameMark`, `frameImage` thumbnails, `TracyLock`/`TracySharedLock`, `TracyGpuContext`, fiber markers, and `ProfilerBackend` SPI integration.
- **`jgdt-nvtx` (`0.1.0`)**: Java 8+ bindings for NVIDIA NVTX3 `v3.7.0`, including `NvtxDomain`, `NvtxRange`, `NvtxStringHandle`, push/pop and cross-thread start/end ranges, marks, categories, `NvtxColors`, and `ProfilerBackend` SPI integration.
- **`jgdt-itt` (`0.1.0`)**: Java 8+ bindings for Intel `ittapi` `v3.28.4`, including `IttDomain`, `IttTaskScope`, `IttFrameScope`, `IttStringHandle`, `IttCounter`, scoped markers, collection pause/resume/detach controls, and `ProfilerBackend` SPI integration.
- **`jgdt-pix` (`0.1.0`)**: Java 8+ bindings for Microsoft `WinPixEventRuntime` `1.0.240308001` on Windows (`x86_64`, `aarch64`), including `attach()`, `load()`, GPU/timing capturer loading, `PixEventScope`, markers, counters, programmatic captures, and `ProfilerBackend` SPI integration.
- **`jgdt-signpost` (`0.1.0`)**: Zero-SDK macOS (`x86_64`, `aarch64`) bindings for Apple `os_signpost` / `os_log` using `dlsym` + Clang `__builtin_os_log_format`, defaulting to Xcode Instruments' `PointsOfInterest` track with `ProfilerBackend` SPI integration.
- **`jgdt-jfr` (`0.1.0`)**: Pure-Java Multi-Release JAR (`--release 8` no-op base + `META-INF/versions/11` `jdk.jfr` events `jgdt.Zone`/`jgdt.Mark`/`jgdt.Frame`/`jgdt.PlotDouble`/`jgdt.PlotLong`) with `ProfilerBackend` SPI integration.
- **`jgdt-aftermath` (`0.1.0`)**: Clean-room Windows/Linux bindings for NVIDIA Nsight Aftermath (`GFSDK_Aftermath_Lib`) with TDR-safe C-side crash dump / `.nvdbg` writers, 4096-slot native marker ring buffer, Windows D3D12 opaque handle helpers, and built-in JSON dump decoding.
- **`jgdt-profiler` (`0.1.0`)**: Optional pure-Java `ServiceLoader` facade (`Profiler`, `ProfileScope`, `TracingExecutor`, `JvmMetricsMonitor`) fanning out instrumentation across all active backends on the runtime classpath.
- **Samples & Documentation**: `samples/lwjgl2-opengl` (Java 8 + OpenGL 3.2 Core Profile RenderDoc demo), `samples/lwjgl3-vulkan` (Vulkan + RenderDoc + Tracy + NVTX + JFR + Aftermath demo with `--headless-verify` CI mode), root and per-module READMEs, `AGENTS.md`, `CONTRIBUTING.md`, `SECURITY.md`, `samples/README.md`, and `.github/` CI/release workflows and issue/PR templates.
