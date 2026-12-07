package net.morphismmc.jgdt.buildlogic.tasks

import net.morphismmc.jgdt.buildlogic.model.NativeTarget
import net.morphismmc.jgdt.buildlogic.services.ZigToolchainService
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.security.MessageDigest
import javax.inject.Inject

/**
 * Invokes `zig build` on a module's `native/build.zig` to cross-compile one
 * jgdt native module for a single target, then emits a `.sha256` sidecar file
 * next to the compiled library for fast streaming verification in NativeLoader.
 */
@CacheableTask
abstract class ZigCompileTask : DefaultTask() {

    @get:Inject
    abstract val execOps: ExecOperations

    @get:Internal
    abstract val zigService: Property<ZigToolchainService>

    @get:Input
    abstract val zigVersion: Property<String>

    @get:Input
    @get:Optional
    abstract val zigExecutableOverride: Property<String>

    @get:Input
    abstract val target: Property<NativeTarget>

    /** Module key; locates the generated `jgdt_<mod>_jni.c` file. */
    @get:Input
    abstract val moduleName: Property<String>

    @get:Input
    abstract val libraryBaseName: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildZonFile: RegularFileProperty

    /** Shared Zig build helper and common headers under root `native/`. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sharedNativeDir: DirectoryProperty

    /** The module's native/ directory (src + vendored includes); tracked for UP-TO-DATE checks. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val nativeSourceDir: DirectoryProperty

    /** Generated JNI C forwarding source directory (`jgdt_<mod>_jni.c`). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val jniCDir: DirectoryProperty

    /** Generated plain-C ABI header directory (`jgdt_<mod>.h`). */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cAbiDir: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val jniHeadersDir: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val jdkIncludeDir: DirectoryProperty

    @get:Internal
    abstract val jniMdDir: DirectoryProperty

    @get:Internal
    abstract val zigGlobalCacheDir: DirectoryProperty

    @get:Internal
    abstract val zigLocalCacheDir: DirectoryProperty

    /** Zig local package directory holding extracted upstream sources (ZIG_LOCAL_PKG_DIR). */
    @get:Internal
    abstract val zigPkgDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputRootDir: DirectoryProperty

    @TaskAction
    fun compile() {
        val nativeTarget = target.get()
        val mod = moduleName.get()
        val libBase = libraryBaseName.get()

        val outRoot = outputRootDir.get().asFile
        outRoot.deleteRecursively()

        val mdDir = jniMdDir.get().asFile.toPath()
        Files.createDirectories(mdDir)
        mdDir.resolve("jni_md.h").toFile().writeText(CROSS_PLATFORM_JNI_MD_H, StandardCharsets.UTF_8)

        val globalCache = zigGlobalCacheDir.get().asFile.toPath()
        val localCache = zigLocalCacheDir.get().asFile.toPath()
        val pkgDir = zigPkgDir.get().asFile.toPath()
        Files.createDirectories(globalCache)
        Files.createDirectories(localCache)
        Files.createDirectories(pkgDir)

        val jniCFile = jniCDir.get().asFile.toPath().resolve("jgdt_${mod}_jni.c")
        val cAbiPath = cAbiDir.get().asFile.toPath()
        val installSubdir = "META-INF/natives/${nativeTarget.classifier}"
        val zigExe = zigService.get().resolveZigExecutable()

        execOps.exec {
            executable = zigExe.absolutePath
            args = listOf(
                "build",
                "--build-file", buildFile.get().asFile.absolutePath,
                "--prefix", outRoot.absolutePath,
                "-Dtarget=${nativeTarget.zigTriple}",
                "-Doptimize=ReleaseFast",
                "-Dlibname=$libBase",
                "-Djdk_include=${jdkIncludeDir.get().asFile.absolutePath}",
                "-Djni_md=${mdDir.toAbsolutePath()}",
                "-Djni_headers=${jniHeadersDir.get().asFile.absolutePath}",
                "-Djni_c=${jniCFile.toAbsolutePath()}",
                "-Dc_abi_include=${cAbiPath.toAbsolutePath()}",
                "-Dinstall_subdir=$installSubdir",
            )
            environment("ZIG_GLOBAL_CACHE_DIR", globalCache.toAbsolutePath().toString())
            environment("ZIG_LOCAL_CACHE_DIR", localCache.toAbsolutePath().toString())
            environment("ZIG_LOCAL_PKG_DIR", pkgDir.toAbsolutePath().toString())
        }

        val libFileName = nativeTarget.libraryFileName(libBase)
        val libFile = outRoot.toPath().resolve(installSubdir).resolve(libFileName)
        check(Files.isRegularFile(libFile)) {
            "Expected compiled native library not found at $libFile"
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(libFile))
        val hex = digest.joinToString("") { "%02x".format(it) }
        Files.write(
            libFile.resolveSibling("$libFileName.sha256"),
            "$hex\n".toByteArray(StandardCharsets.US_ASCII),
        )
    }

    companion object {
        private val CROSS_PLATFORM_JNI_MD_H: String by lazy {
            requireNotNull(ZigCompileTask::class.java.getResource("jni_md.h")) {
                "jni_md.h missing from build-logic classpath"
            }.readText(StandardCharsets.UTF_8)
        }
    }
}
