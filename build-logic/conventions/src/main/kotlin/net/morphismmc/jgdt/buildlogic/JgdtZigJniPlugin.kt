package net.morphismmc.jgdt.buildlogic

import net.morphismmc.jgdt.buildlogic.model.NativeTarget
import net.morphismmc.jgdt.buildlogic.model.PackagingMode
import net.morphismmc.jgdt.buildlogic.services.ZigToolchainService
import net.morphismmc.jgdt.buildlogic.tasks.FetchNativeDepsTask
import net.morphismmc.jgdt.buildlogic.tasks.GenerateBindingsTask
import net.morphismmc.jgdt.buildlogic.tasks.GenerateNativeLoaderTask
import net.morphismmc.jgdt.buildlogic.tasks.ZigCompileTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.provider.Provider
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.jvm.tasks.Jar
import org.gradle.language.jvm.tasks.ProcessResources
import java.io.File

class JgdtZigJniPlugin : Plugin<Project> {

    companion object {
        const val GENERATED_JAVA25_DIR_REL = "generated/sources/jgdt-bindings/java25/main"
        const val GENERATED_JAVA_MAIN_DIR_REL = "generated/sources/jgdt-bindings/java/main"
        const val GENERATED_JNI_C_DIR_REL = "generated/sources/jgdt-bindings/jni-c"
        const val GENERATED_C_ABI_DIR_REL = "generated/sources/jgdt-bindings/c-abi"
    }

    override fun apply(project: Project) {
        project.pluginManager.apply(JgdtJavaLibraryPlugin::class.java)

        val jgdtNative = project.extensions.create("jgdtNative", JgdtNativeExtension::class.java).apply {
            moduleName.convention(project.name)
            libraryName.convention(moduleName.map { "jgdt_$it" })
            nativePackage.convention(moduleName.map { "${project.group}.$it" })
            bindingsFile.convention(project.layout.projectDirectory.file("bindings.jgdt"))
            packagingMode.convention(PackagingMode.EMBEDDED)
        }

        val libsCatalog = project.extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        val pinnedZigVersion = libsCatalog.findVersion("zig").get().requiredVersion
        val zigExecutableProp = project.providers.gradleProperty("jgdt.zigExecutable")
            .orElse(project.providers.environmentVariable("JGDT_ZIG_EXECUTABLE"))

        val zigToolchainService = project.gradle.sharedServices.registerIfAbsent(
            "jgdtZigToolchain",
            ZigToolchainService::class.java,
        ) {
            parameters.zigVersion.set(pinnedZigVersion)
            parameters.gradleUserHome.set(project.gradle.gradleUserHomeDir)
            parameters.zigExecutableOverride.set(zigExecutableProp)
        }

        val generateNativeLoader = project.tasks.register("generateNativeLoader", GenerateNativeLoaderTask::class.java) {
            targetPackage.set(jgdtNative.nativePackage)
            outputDir.set(project.layout.buildDirectory.dir("generated/sources/native-loader/java/main"))
        }

        val generateBindings = project.tasks.register("generateBindings", GenerateBindingsTask::class.java) {
            bindingsFile.set(jgdtNative.bindingsFile)
            nativePackage.set(jgdtNative.nativePackage)
            libraryName.set(jgdtNative.libraryName)
            moduleName.set(jgdtNative.moduleName)
            javaMainDir.set(project.layout.buildDirectory.dir(GENERATED_JAVA_MAIN_DIR_REL))
            java25Dir.set(project.layout.buildDirectory.dir(GENERATED_JAVA25_DIR_REL))
            jniCDir.set(project.layout.buildDirectory.dir(GENERATED_JNI_C_DIR_REL))
            cAbiDir.set(project.layout.buildDirectory.dir(GENERATED_C_ABI_DIR_REL))
        }

        project.extensions.getByType(SourceSetContainer::class.java).named("main") {
            java.srcDir(generateNativeLoader.flatMap { it.outputDir })
            java.srcDir(generateBindings.flatMap { it.javaMainDir })
        }

        JgdtJavaLibraryPlugin.registerJava25Sources(project, generateBindings.flatMap { it.java25Dir })

        // The openjavaformat spotlessJava* tasks walk every java srcDir eagerly;
        // they must run after the generated source dirs actually exist.
        project.tasks.matching { it.name.startsWith("spotless") }.configureEach {
            dependsOn(generateNativeLoader, generateBindings)
        }

        project.afterEvaluate {
            configureNatives(
                project,
                jgdtNative,
                generateBindings,
                zigToolchainService,
                pinnedZigVersion,
                zigExecutableProp,
            )
        }
    }

    private fun configureNatives(
        project: Project,
        jgdtNative: JgdtNativeExtension,
        generateBindings: TaskProvider<GenerateBindingsTask>,
        zigToolchainService: Provider<ZigToolchainService>,
        pinnedZigVersion: String,
        zigExecutableProp: Provider<String>,
    ) {
        val allTargets = project.providers.gradleProperty("jgdt.allTargets")
            .map { it.toBoolean() }
            .orElse(false)
            .get()
        val targetsFilter = project.providers.gradleProperty("jgdt.targets")
            .orNull
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()

        val configuredTargets = jgdtNative.targets.get()
        val hostTarget = NativeTarget.currentHost()
        val activeTargets = when {
            targetsFilter != null -> configuredTargets.filter { targetsFilter.contains(it.classifier) }
            allTargets -> configuredTargets.toList()
            hostTarget != null && configuredTargets.contains(hostTarget) -> listOf(hostTarget)
            else -> emptyList()
        }

        if (activeTargets.isEmpty()) {
            project.logger.lifecycle(
                "[jgdt] No active native targets for ${project.path} (host=$hostTarget, configured=$configuredTargets, allTargets=$allTargets)"
            )
        }

        val compileJavaTask = project.tasks.named("compileJava", JavaCompile::class.java)
        val javaHome = project.providers.systemProperty("java.home").get()
        val jdkInclude = File(javaHome, "include").let { direct ->
            if (direct.isDirectory) direct else File(File(javaHome).parentFile, "include")
        }

        val sharedNativeDir = project.isolated.rootProject.projectDirectory.dir("native")
        val moduleNativeDir = project.layout.projectDirectory.dir("native")
        val moduleBuildFile = moduleNativeDir.file("build.zig")
        val moduleBuildZonFile = moduleNativeDir.file("build.zig.zon")
        val zigGlobalCache = File(project.gradle.gradleUserHomeDir, "caches/jgdt-zig-build-cache")
        val zigPkgDir = File(project.gradle.gradleUserHomeDir, "caches/jgdt-zig-pkg")

        val fetchNativeDeps = project.tasks.register("fetchNativeDeps", FetchNativeDepsTask::class.java) {
            group = "build"
            description = "Fetches upstream Zig package dependencies for this module."
            usesService(zigToolchainService)
            zigService.set(zigToolchainService)
            zigVersion.set(pinnedZigVersion)
            zigExecutableOverride.set(zigExecutableProp)
            buildFile.set(moduleBuildFile)
            buildZonFile.set(moduleBuildZonFile)
            zigGlobalCacheDir.set(zigGlobalCache)
            zigLocalCacheDir.set(project.layout.buildDirectory.dir("tmp/zig-local-cache-fetch"))
            this.zigPkgDir.set(zigPkgDir)
        }

        val compileTasks = activeTargets.map { target ->
            val taskName = "compileNative${target.taskNameSuffix()}"
            project.tasks.register(taskName, ZigCompileTask::class.java) {
                dependsOn(compileJavaTask, fetchNativeDeps, generateBindings)
                usesService(zigToolchainService)
                zigService.set(zigToolchainService)
                zigVersion.set(pinnedZigVersion)
                zigExecutableOverride.set(zigExecutableProp)
                this.target.set(target)
                moduleName.set(jgdtNative.moduleName)
                libraryBaseName.set(jgdtNative.libraryName)
                buildFile.set(moduleBuildFile)
                buildZonFile.set(moduleBuildZonFile)
                this.sharedNativeDir.set(sharedNativeDir)
                nativeSourceDir.set(moduleNativeDir)
                jniCDir.set(generateBindings.flatMap { it.jniCDir })
                cAbiDir.set(generateBindings.flatMap { it.cAbiDir })
                jniHeadersDir.set(compileJavaTask.flatMap { it.options.headerOutputDirectory })
                jdkIncludeDir.set(jdkInclude)
                jniMdDir.set(project.layout.buildDirectory.dir("tmp/jgdt-jni-md/${target.classifier}"))
                zigGlobalCacheDir.set(zigGlobalCache)
                zigLocalCacheDir.set(project.layout.buildDirectory.dir("tmp/zig-local-cache/${target.classifier}"))
                this.zigPkgDir.set(zigPkgDir)
                outputRootDir.set(project.layout.buildDirectory.dir("natives/${target.classifier}"))
            }
        }

        project.tasks.register("compileNatives") {
            group = "build"
            description = "Compiles JNI native libraries for active targets."
            dependsOn(compileTasks)
        }

        if (!allTargets) {
            project.pluginManager.withPlugin("maven-publish") {
                val message = "[jgdt] ${project.path} is being published without -Pjgdt.allTargets=true: " +
                    "artifacts will embed only the host native."
                val allowPartial = project.providers.gradleProperty("jgdt.allowPartialPublish")
                    .map { it.toBoolean() }
                    .orElse(false)
                    .get()
                project.tasks.named("publishToMavenLocal") {
                    doFirst { logger.warn("$message For full releases use -Pjgdt.allTargets=true.") }
                }
                if (!allowPartial) {
                    project.tasks.named("publish") {
                        doFirst {
                            throw GradleException(
                                "$message Refusing remote publish. Use -Pjgdt.allTargets=true " +
                                    "or -Pjgdt.allowPartialPublish=true to publish anyway."
                            )
                        }
                    }
                }
            }
        }

        when (jgdtNative.packagingMode.get()) {
            PackagingMode.EMBEDDED -> {
                project.tasks.named("processResources", ProcessResources::class.java) {
                    for (compileTask in compileTasks) {
                        from(compileTask.flatMap { it.outputRootDir })
                    }
                    filesMatching("META-INF/licenses/**") {
                        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
                    }
                }
            }

            PackagingMode.CLASSIFIER -> configureClassifierPackaging(project, hostTarget, activeTargets, compileTasks)
        }
    }

    private fun configureClassifierPackaging(
        project: Project,
        hostTarget: NativeTarget?,
        activeTargets: List<NativeTarget>,
        compileTasks: List<TaskProvider<ZigCompileTask>>,
    ) {
        val hostNativeRuntime = project.configurations.create("hostNativeRuntime")
        hostNativeRuntime.isCanBeConsumed = true
        hostNativeRuntime.isCanBeResolved = false

        if (hostTarget != null) {
            val hostTask = compileTasks.find { it.name == "compileNative${hostTarget.taskNameSuffix()}" }
            if (hostTask != null) {
                project.tasks.named("processTestResources", ProcessResources::class.java) {
                    from(hostTask.flatMap { it.outputRootDir })
                }
            }
        }

        val nativeJars = activeTargets.zip(compileTasks).map { (target, compileTask) ->
            val jarTask = project.tasks.register("jarNatives${target.taskNameSuffix()}", Jar::class.java) {
                group = "build"
                description = "Packages native binaries for ${target.classifier}."
                archiveClassifier.set("natives-${target.classifier}")
                from(compileTask.flatMap { it.outputRootDir })
            }
            if (target == hostTarget) {
                project.artifacts.add(hostNativeRuntime.name, jarTask)
            }
            jarTask
        }

        project.tasks.named("assemble") {
            dependsOn(nativeJars)
        }

        project.pluginManager.withPlugin("maven-publish") {
            project.extensions.configure(PublishingExtension::class.java) {
                publications.withType(MavenPublication::class.java).configureEach {
                    for (nativeJar in nativeJars) {
                        artifact(nativeJar)
                    }
                }
            }
        }
    }
}
