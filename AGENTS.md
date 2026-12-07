# AGENTS.md

Guidelines for coding agents working in **jgdt** (Java Graphics Debugging Toolkit): zero-dependency Java 8+ bindings for graphics debugging and profiling tools with Java 25+ Panama FFM Multi-Release acceleration and Zig-compiled native libraries.

## Toolchains & Repository Layout

- **JDK 25 required to build**: `JgdtJavaLibraryPlugin` binds `compileJava25` (and `compileJava11` when `src/main/java11` exists) to Java 25 via `JavaToolchainService` while compiling `main`/`test` with `--release 8`. Java 8–24 runtimes use JNI (or Java 11 MRJAR tiers); Java 25+ uses `META-INF/versions/25` Panama FFM (`SymbolLookup.libraryLookup`).
- **Zig `0.17.1`**: `ZigToolchainService` auto-downloads, SHA-256 verifies, and caches Zig under `$GRADLE_USER_HOME/caches/jgdt-zig` (override via `-Pjgdt.zigExecutable=<path>` or `JGDT_ZIG_EXECUTABLE`).
- **Key directories**:
  - `build-logic/conventions/` — Gradle plugins (`JgdtJavaLibraryPlugin`, `JgdtZigJniPlugin`, `JgdtSpotlessPlugin`, `JgdtPublishPlugin`), the JGDT Binding Language (JBL, `.jgdt`) parser + emitters (`bindings/`), and embedded templates (`NativeLoader.java.template`, `jni_md.h`).
  - `native/` — Shared Zig build helper (`build.zig`, `build.zig.zon`) and plain-C/JNI headers (`native/common/jgdt_export.h`, `native/common/jgdt_jni.h`).
  - `modules/<mod>/` — `renderdoc`, `tracy`, `nvtx`, `itt`, `pix`, `signpost`, `aftermath` (native-backed MR-JARs, each owning its `bindings.jgdt`, `native/build.zig`, and `native/build.zig.zon`), `jfr` (pure-Java 8/11 MR-JAR), `profiler` (pure-Java `ServiceLoader` aggregator), and `bom` (`jgdt-bom` `java-platform` BOM).
  - `samples/` — `lwjgl2-opengl` (Java 8 + OpenGL 3.2 Core Profile) and `lwjgl3-vulkan` (Vulkan + RenderDoc + Tracy + NVTX + JFR + Aftermath).

## Essential Commands

Run with `./gradlew` (or `.\gradlew.bat` on Windows):

```bash
# Build host natives and run all checks/tests
./gradlew build

# Cross-compile all configured targets (windows/linux/macos x x86_64/aarch64)
./gradlew build -Pjgdt.allTargets=true

# Compile natives for specific target classifiers only
./gradlew :modules:<mod>:compileNatives -Pjgdt.targets=windows-x86_64,linux-x86_64

# Test build-logic binding generator or a single module
./gradlew :build-logic:conventions:test
./gradlew :modules:<mod>:test

# Verify the Java 8 JNI runtime path (requires a JDK 8 installation)
./gradlew test -Pjgdt.testJavaVersion=8

# Run headless Vulkan + RenderDoc + Tracy + NVTX + JFR + Aftermath integration sample
./gradlew :samples:lwjgl3-vulkan:run --args="--headless-verify"

# Pre-fetch upstream Zig package dependencies across all modules (offline prep)
./gradlew fetchNativeDeps

# Format Java sources (Spotless + openjavaformat; depends on codegen tasks)
./gradlew spotlessCheck
./gradlew spotlessApply
```

## Architecture & Codegen Invariants

### Single Source of Truth (`bindings.jgdt`)

Never hand-write JNI boilerplate or FFM downcalls. Every native module's transport boundary is declared once in `modules/<mod>/bindings.jgdt` and parsed by `BindingsParser` (`build-logic/.../bindings/`), which delegates to four emitters under `bindings/emitters/`:

`GenerateBindingsTask` emits four synchronized artifacts under `build/generated/sources/jgdt-bindings/` (**never edit generated files**):

1. `c-abi/jgdt_<mod>.h` — Plain-C ABI header (no `<jni.h>` types).
2. `jni-c/jgdt_<mod>_jni.c` — Thin C11 JNI forwarding shell using stack-buffered helpers in `native/common/jgdt_jni.h`.
3. `java/main/.../*Natives.java` — Java 8 JNI class (`native` methods + `NativeLoader`).
4. `java25/main/.../*Natives.java` — Java 25 Panama FFM class (`META-INF/versions/25`, zero JNI).

`GenerateNativeLoaderTask` expands `build-logic/conventions/src/main/resources/net/morphismmc/jgdt/buildlogic/tasks/NativeLoader.java.template` into each module's package. Edit the template, never the generated copy.

### Plain-C Core Separation

Handwritten native implementations in `modules/<mod>/native/src/jgdt_<mod>.c` (or `.cpp` for `tracy`):
- Must `#include "jgdt_<mod>.h"` and `"jgdt_export.h"`.
- Must export entry points with `JGDT_EXPORT`.
- Must **never** include `<jni.h>` or use JNI types; all JNI marshalling lives in the generated C11 shell (`jgdt_<mod>_jni.c`).

### JGDT Binding Language (JBL) & `CallMode` Rules

Enforced at generation time by `BindingsModel.validate()` in `BindingsModel.kt`:

- **`CallMode.STANDARD`**: Default downcall (no annotation). Required for any function that performs I/O, allocates large buffers, or acquires locks (including Tracy zones/frames under `-DTRACY_FIBERS` where `m_serialLock` is taken).
- **`@critical` (`CallMode.CRITICAL`, `Linker.Option.critical(false)`)**: Strictly for non-blocking leaf calls with `ScalarType` parameters and `ScalarReturn` only.
- **`@critical_heap` (`CallMode.CRITICAL_HEAP`, `Linker.Option.critical(true)`)**: Strictly for non-blocking leaf calls using only `ScalarType`, `in<T>`, or `out<T, N>` and returning `ScalarReturn`.
- **Status-return safety**: Functions returning `i32` or `u32` (where `0` can indicate `S_OK`/success) must mark all string and span parameters nullable (`?`) without `stack=...` (and must not use `buffer`), preventing silent pre-call default-`0` returns.
- **String & lifetime types**: Use `utf8`, `utf16`, or `os_path` (`jgdt_os_char_t`: `uint16_t` on Windows, `char` on POSIX) for inputs. Use `borrowed<utf8>` for static/library-owned return strings and `owned<utf8>(freeSymbol)` for heap strings freed immediately after copy.

## Workflow: Adding or Modifying a Native Binding

1. Declare or update the `fn(...)` entry in `modules/<mod>/bindings.jgdt` (using `c_prefix` derivation or `@c("...")` override).
2. Implement the matching `JGDT_EXPORT` function in `modules/<mod>/native/src/jgdt_<mod>.c` (or `.cpp`). If adding source files, compiler flags, or system libraries, update `modules/<mod>/native/build.zig` (and `modules/<mod>/native/build.zig.zon` if adding upstream deps).
3. Expose the public Java 8+ API in `modules/<mod>/src/main/java/...` and update the module's `NoOp*` fallback so unsupported OSes or unattached sessions never throw `UnsatisfiedLinkError`.
4. Add unit/integration coverage in `modules/<mod>/src/test/java/...` and (if applicable) update `BindingsGeneratorTest.kt`.
5. Run `./gradlew :build-logic:conventions:test :modules:<mod>:check spotlessApply`.

## Code Style & Guardrails

- **Java 8 compatibility**: `src/main/java` and `src/test/java` compile with `--release 8` (4-space indent per `.editorconfig`). Never use Java 9+ APIs in shared/test sources; Java 11+ pure-Java MRJAR overrides (e.g. `jfr`) belong in `src/main/java11`, and JDK 25-only handwritten sources (if any) belong in `src/main/java25`.
- **Zero runtime dependencies**: Published modules must stay dependency-free at runtime (`:modules:profiler` is `compileOnly` in `tracy`, `nvtx`, `itt`, `pix`, `signpost`, `jfr`; `ProfilerBackend` implementations are discovered via `META-INF/services/net.morphismmc.jgdt.profiler.ProfilerBackend`).
- **Publishing safety**: `JgdtZigJniPlugin` rejects remote `publish` unless `-Pjgdt.allTargets=true` (or `-Pjgdt.allowPartialPublish=true`) is provided. `JgdtPublishPlugin` reads `mavenRepoUrl` / `MAVEN_REPO_URL` (falling back to `jgdt.mavenUrl` / `JGDT_MAVEN_URL`) and signs artifacts optionally when a PGP signing key (`signingInMemoryKey` / `ORG_GRADLE_PROJECT_signingInMemoryKey` / `signing.keyId`) is configured.
- **Test harness note**: `JgdtJavaLibraryPlugin` wires `test` to run against the built Multi-Release `jar` (not raw class directories) and passes `--enable-native-access=ALL-UNNAMED` when testing on JDK 24+.
