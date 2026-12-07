package net.morphismmc.jgdt.buildlogic.tasks

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files

@CacheableTask
abstract class GenerateNativeLoaderTask : DefaultTask() {

    @get:Input
    abstract val targetPackage: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val pkg = targetPackage.get()
        val content = TEMPLATE.replace("@PACKAGE@", pkg)

        val outRoot = outputDir.get().asFile
        outRoot.deleteRecursively()
        val outFile = outRoot.toPath()
            .resolve(pkg.replace('.', '/'))
            .resolve("NativeLoader.java")
        Files.createDirectories(outFile.parent)
        outFile.toFile().writeText(content, StandardCharsets.UTF_8)
    }

    companion object {
        private val TEMPLATE: String by lazy {
            requireNotNull(GenerateNativeLoaderTask::class.java.getResource("NativeLoader.java.template")) {
                "NativeLoader.java.template missing from build-logic classpath"
            }.readText(StandardCharsets.UTF_8)
        }
    }
}
