# Security Policy

## Supported Versions

Each `jgdt` module is versioned independently. Security fixes are applied to the current release line of each module:

| Module | Supported Version | Status |
| :--- | :--- | :--- |
| `jgdt-renderdoc` | `0.1.x` | Supported |
| `jgdt-tracy` | `0.15.0-0.1.x` | Supported |
| `jgdt-nvtx` | `0.1.x` | Supported |
| `jgdt-itt` | `0.1.x` | Supported |
| `jgdt-pix` | `0.1.x` | Supported |
| `jgdt-signpost` | `0.1.x` | Supported |
| `jgdt-jfr` | `0.1.x` | Supported |
| `jgdt-aftermath` | `0.1.x` | Supported |
| `jgdt-profiler` | `0.1.x` | Supported |

## Reporting a Vulnerability

Please **do not** report security vulnerabilities through public GitHub issues or pull requests.

Instead, report vulnerabilities privately via [GitHub Private Vulnerability Reporting](https://github.com/morphismx/jgdt/security/advisories/new). Please include:

- Affected module(s) and version(s)
- Target OS, architecture, and Java runtime version (including whether JNI or Java 25+ Panama FFM was active)
- Reproduction steps or a minimal proof of concept
- Potential impact and any suggested remediation

We will acknowledge receipt, investigate the report, and coordinate a fix and advisory before public disclosure.

## Security Architecture & Trust Boundaries

### Build-Time Supply Chain

- **Toolchain verification**: `ZigToolchainService` verifies downloaded Zig `0.17.1` archives against pinned SHA-256 checksums before use.
- **Content-hashed native dependencies**: Upstream C/C++ dependencies in each module's `native/build.zig.zon` are pinned by immutable archive URLs and Zig content hashes.
- **Signed multi-target releases**: `JgdtZigJniPlugin` and `JgdtPublishPlugin` reject remote `publish` runs unless `-Pjgdt.allTargets=true` (or `-Pjgdt.allowPartialPublish=true`) and a PGP signing key are supplied.

### Runtime Native Extraction (`NativeLoader`)

Each native-backed module extracts its bundled shared library via the generated `NativeLoader`:

- **Per-user cache isolation**: Libraries extract into `${java.io.tmpdir}/jgdt-<user>/<lib>-<sha256-prefix>/` (overridable via `-Djgdt.cache.dir`), avoiding cross-user `/tmp` collisions.
- **Integrity & symlink checks**: Bundled `.sha256` sidecar digests are verified during streaming extraction; existing cache entries are checked with `LinkOption.NOFOLLOW_LINKS`, file size, and SHA-256 digest before reuse.
- **Owner-only permissions & atomic moves**: Cache directories and extracted binaries are restricted to owner permissions (`rwx------` on POSIX where supported) and committed via atomic temp-file replacement.

### Explicit Library Override Flags

By design, the following overrides load user-specified native binaries directly into the JVM process:

- `-Djgdt.jni.path.<lib>` and `-Djgdt.jni.path`
- `-Djgdt.renderdoc.path` (`JGDT_RENDERDOC_PATH`, `RENDERDOC_PATH`)
- `-Djgdt.nvtx.path` (`NVTX_INJECTION64_PATH`)
- `-Djgdt.itt.path` (`INTEL_LIBITTNOTIFY64`)
- `-Djgdt.pix.path` (`JGDT_PIX_PATH`, `PIX_PATH`)
- `-Djgdt.aftermath.path` (`JGDT_AFTERMATH_PATH`, `AFTERMATH_PATH`, `NVSDK_AFTERMATH_DIR`)

Ensure these properties and environment variables are only set from trusted process configurations.
