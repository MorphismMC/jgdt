package net.morphismmc.jgdt.buildlogic.tasks

import net.morphismmc.jgdt.buildlogic.services.ZigToolchainService
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import javax.inject.Inject

/**
 * Fetches all upstream package dependencies declared in a module's `native/build.zig.zon`.
 * Modules with no remote `.url` dependencies return immediately without spawning `zig`.
 */
abstract class FetchNativeDepsTask : DefaultTask() {

    @get:Inject
    abstract val execOps: ExecOperations

    @get:Internal
    abstract val zigService: Property<ZigToolchainService>

    @get:Input
    abstract val zigVersion: Property<String>

    @get:Input
    @get:Optional
    abstract val zigExecutableOverride: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildZonFile: RegularFileProperty

    @get:Internal
    abstract val zigGlobalCacheDir: DirectoryProperty

    @get:Internal
    abstract val zigLocalCacheDir: DirectoryProperty

    @get:Internal
    abstract val zigPkgDir: DirectoryProperty

    @TaskAction
    fun fetch() {
        val zonText = buildZonFile.get().asFile.readText(StandardCharsets.UTF_8)
        if (!zonText.contains(".url")) {
            return
        }

        val globalCache = zigGlobalCacheDir.get().asFile.toPath()
        val localCache = zigLocalCacheDir.get().asFile.toPath()
        val pkgDir = zigPkgDir.get().asFile.toPath()
        Files.createDirectories(globalCache)
        Files.createDirectories(localCache)
        Files.createDirectories(pkgDir)

        val zigExe = zigService.get().resolveZigExecutable()

        execOps.exec {
            executable = zigExe.absolutePath
            args = listOf(
                "build",
                "--build-file", buildFile.get().asFile.absolutePath,
                "--fetch=all",
            )
            environment("ZIG_GLOBAL_CACHE_DIR", globalCache.toAbsolutePath().toString())
            environment("ZIG_LOCAL_CACHE_DIR", localCache.toAbsolutePath().toString())
            environment("ZIG_LOCAL_PKG_DIR", pkgDir.toAbsolutePath().toString())
        }
    }
}
