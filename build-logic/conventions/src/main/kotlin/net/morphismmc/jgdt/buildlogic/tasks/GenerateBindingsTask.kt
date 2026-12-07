package net.morphismmc.jgdt.buildlogic.tasks

import net.morphismmc.jgdt.buildlogic.bindings.BindingsParser
import net.morphismmc.jgdt.buildlogic.bindings.emitters.CHeaderEmitter
import net.morphismmc.jgdt.buildlogic.bindings.emitters.Java25FfmEmitter
import net.morphismmc.jgdt.buildlogic.bindings.emitters.Java8Emitter
import net.morphismmc.jgdt.buildlogic.bindings.emitters.JniCEmitter
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Emits all four binding artifacts from a module's `bindings.jgdt` (JGDT Binding Language / JBL) file:
 *
 *  - Plain-C ABI header `jgdt_<mod>.h`
 *  - Thin JNI forwarding shell `jgdt_<mod>_jni.c`
 *  - Java 8 `*Natives.java` (native method declarations + `<clinit>` load)
 *  - Java 25 FFM `*Natives.java` (`MethodHandle` downcalls, no JNI)
 */
@CacheableTask
abstract class GenerateBindingsTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val bindingsFile: RegularFileProperty

    @get:Input
    abstract val nativePackage: Property<String>

    @get:Input
    abstract val libraryName: Property<String>

    /** Module key; drives the generated C file/header names (`jgdt_<mod>.h`). */
    @get:Input
    abstract val moduleName: Property<String>

    @get:OutputDirectory
    abstract val javaMainDir: DirectoryProperty

    @get:OutputDirectory
    abstract val java25Dir: DirectoryProperty

    @get:OutputDirectory
    abstract val jniCDir: DirectoryProperty

    @get:OutputDirectory
    abstract val cAbiDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val model = BindingsParser.parse(bindingsFile.get().asFile)
        val pkg = nativePackage.get()
        val libName = libraryName.get()
        val mod = moduleName.get()
        val cls = model.nativesClass
        val pkgPath = pkg.replace('.', '/')

        val java8Root = javaMainDir.get().asFile
        val java25Root = java25Dir.get().asFile
        val jniCRoot = jniCDir.get().asFile
        val cAbiRoot = cAbiDir.get().asFile

        java8Root.deleteRecursively()
        java25Root.deleteRecursively()
        jniCRoot.deleteRecursively()
        cAbiRoot.deleteRecursively()

        writeFile(cAbiRoot, "jgdt_$mod.h", CHeaderEmitter.emit(mod, model))
        writeFile(java8Root, "$pkgPath/$cls.java", Java8Emitter.emit(pkg, cls, libName, model))
        writeFile(java25Root, "$pkgPath/$cls.java", Java25FfmEmitter.emit(pkg, cls, libName, model))
        writeFile(jniCRoot, "jgdt_${mod}_jni.c", JniCEmitter.emit(pkg, cls, mod, model))
    }

    private fun writeFile(root: File, rel: String, content: String) {
        val out = File(root, rel)
        out.parentFile.mkdirs()
        out.writeText(content, StandardCharsets.UTF_8)
    }
}
