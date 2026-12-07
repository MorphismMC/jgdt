# Contributing to jgdt

Thank you for contributing to **jgdt** (Java Graphics Debugging Toolkit)! This guide covers local toolchain setup, architecture invariants, binding development, formatting, and the release workflow.

## Prerequisites & Toolchains

- **JDK 25 (required to build)**: `JgdtJavaLibraryPlugin` binds `compileJava25` (and `compileJava11` when `src/main/java11` exists) to Java 25 via Gradle's `JavaToolchainService` to compile `META-INF/versions/25` Panama FFM and `META-INF/versions/11` MRJAR classes, while `main` and `test` target `--release 8`.
- **JDK 8 (optional, recommended for full verification)**: Required to run the Java 8 JNI-only test suite (`-Pjgdt.testJavaVersion=8`) and to execute `:samples:lwjgl2-opengl:run` (`-Pjgdt.sampleJavaHome=/path/to/jdk8`).
- **Zig `0.17.1` (auto-managed)**: `ZigToolchainService` automatically downloads, SHA-256 verifies, and caches Zig under `$GRADLE_USER_HOME/caches/jgdt-zig`.
  - Override with `-Pjgdt.zigExecutable=<path>` or `JGDT_ZIG_EXECUTABLE`.
  - Pre-fetch all upstream C/C++ packages (`modules/<mod>/native/build.zig.zon`) for offline builds via `./gradlew fetchNativeDeps`.

## Repository Layout

| Path | Purpose |
| :--- | :--- |
| `build-logic/conventions/` | Gradle convention plugins, JGDT Binding Language (JBL) parser/emitters, and `NativeLoader.java.template` |
| `docs/binding-language.md` | JGDT Binding Language (JBL) syntax specification and evolution roadmap |
| `native/` | Shared Zig `buildModule` helper (`build.zig`) and common plain-C/JNI headers (`jgdt_export.h`, `jgdt_jni.h`) |
| `modules/<mod>/` | Native-backed MR-JARs (`renderdoc`, `tracy`, `nvtx`, `itt`, `pix`, `signpost`, `aftermath`, each with `bindings.jgdt` + `native/build.zig[.zon]`), pure-Java 8/11 MR-JAR (`jfr`), and pure-Java `profiler` |
| `editors/jgdt-syntax/` | Optional TextMate syntax highlighting bundle for JGDT Binding Language (`*.jgdt`) files (IntelliJ IDEA / VS Code) |
| `samples/` | Runnable integration samples (`lwjgl2-opengl`, `lwjgl3-vulkan`) |

## Adding or Modifying a Native Binding

Never hand-write JNI boilerplate or Panama FFM downcalls. Every native module's transport boundary is generated from a single source of truth:

1. **Declare the binding spec**: Add or update the `fn(...)` entry in `modules/<mod>/bindings.jgdt` (see the [JGDT Binding Language specification](docs/binding-language.md)).
   - Use `@critical` (`Linker.Option.critical(false)`) only for non-blocking leaf calls with scalar parameters and a scalar return.
   - Use `@critical_heap` (`Linker.Option.critical(true)`) only for non-blocking leaf calls using scalar, `in<T>`, or `out<T, N>` parameters and a scalar return.
   - Omit `@critical*` (`CallMode.STANDARD`) for any function performing I/O, large allocations, or lock acquisition (including Tracy functions taking `m_serialLock` under `-DTRACY_FIBERS`).
   - Functions returning `i32` or `u32` (where `0` can mean `S_OK`/success) must mark all string and span parameters nullable (`?`) without `stack=...` (and must not use `buffer`).
   - Choose `utf8`, `utf16`, or `os_path` for inputs, and `borrowed<utf8>` (static/library-owned) or `owned<utf8>(freeSymbol)` (freed after copy) for returned C strings.
2. **Implement the plain-C/C++ core**: Add the matching `JGDT_EXPORT` function in `modules/<mod>/native/src/jgdt_<mod>.c` (or `.cpp` for `tracy`), including `"jgdt_<mod>.h"` and `"jgdt_export.h"`.
   - Never include `<jni.h>` in handwritten native core files.
   - If adding source files, compiler flags, or system libraries, update `modules/<mod>/native/build.zig`. When adding or upgrading upstream SDKs in `modules/<mod>/native/build.zig.zon`, use `.zip` archives (not `.tar.gz`, for Windows symlink portability) via `zig fetch --save=<dep_name> <url>`.
3. **Expose the Java 8+ API**: Update the public API in `modules/<mod>/src/main/java/...` and the module's `NoOp*` fallback so unsupported OSes or unattached tools never throw `UnsatisfiedLinkError`. Keep `src/main/java` and `src/test/java` strictly compatible with Java 8 (`--release 8`), with zero runtime transitive dependencies; place Java 11+ pure-Java MRJAR overrides (such as `jfr`) in `src/main/java11`.
4. **Add tests**: Add unit/integration coverage in `modules/<mod>/src/test/java/...`, and update `build-logic/conventions/src/test/kotlin/net/morphismmc/jgdt/buildlogic/bindings/BindingsGeneratorTest.kt` if codegen behavior changed.

## Formatting & Pre-PR Verification

Per `.editorconfig`, source files default to 4-space indentation, while config/data/docs files (`*.{yml,yaml,json,toml,xml,nix,md}`) use 2-space indentation, UTF-8, and LF line endings (except `.bat`).

Run these checks before opening a pull request:

```bash
# Format Java sources (Spotless + openjavaformat)
./gradlew spotlessApply

# Run codegen tests, host native compilation, Spotless check, and module tests
./gradlew check

# Verify the Java 8 JNI runtime path (requires a JDK 8 installation)
./gradlew test -Pjgdt.testJavaVersion=8

# Cross-compile all configured targets across all modules
./gradlew build -Pjgdt.allTargets=true

# Run headless Vulkan + RenderDoc + Tracy + NVTX + JFR + Aftermath integration verification
./gradlew :samples:lwjgl3-vulkan:run --args="--headless-verify"
```

## Pull Requests & Commits

- Keep changes focused and scoped to the task; never edit generated files under `build/generated/`.
- Use clear, descriptive commit messages (e.g. Conventional Commits such as `feat(tracy): ...`, `fix(renderdoc): ...`, `docs(readme): ...`).

## Release Process

This repository uses [Release Please](https://github.com/googleapis/release-please) and expects [Conventional Commits](https://www.conventionalcommits.org/):

- `feat: ...` (or `feat(scope): ...`) -> minor release bump
- `fix: ...` (or `fix(scope): ...`) -> patch release bump
- `feat!: ...` / `BREAKING CHANGE:` -> major release bump (minor bump while the project is pre-1.0)
- `chore:`, `docs:`, `refactor:`, `test:`, `ci:`, `build:` -> non-release commits (unless breaking)

Release Please manages root `gradle.properties` (`version`), `README.md` (`jgdt-bom` coordinate), `.release-please-manifest.json`, and `CHANGELOG.md` via automated Release PRs (`v<version>`). `jgdt-tracy` automatically derives its version as `<tracy.upstreamVersion>-<version>` (for example `0.15.0-0.1.0`). Do not manually edit release tags.

When Release Please creates a GitHub Release (or when triggering `.github/workflows/release-please.yml` manually via `workflow_dispatch`), CI builds with `-Pjgdt.allTargets=true`, verifies all checks, and publishes all modules and `jgdt-bom` to `https://repo.morphismmc.net/releases` using these repository secrets:

| Secret | Description |
| :--- | :--- |
| `MORPHISMMC_MAVEN_USERNAME` | HTTP Basic auth username |
| `MORPHISMMC_MAVEN_PASSWORD` | HTTP Basic auth password / token |
| `RELEASE_PLEASE_TOKEN` | Optional PAT if PRs created by Release Please must trigger CI checks |
| `PGP_SIGNING_KEY` | Optional ASCII-armored PGP private key for `.asc` artifact signatures |
| `PGP_SIGNING_PASSWORD` | Optional passphrase for `PGP_SIGNING_KEY` |
