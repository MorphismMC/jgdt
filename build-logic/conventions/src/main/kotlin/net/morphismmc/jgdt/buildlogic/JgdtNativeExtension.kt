package net.morphismmc.jgdt.buildlogic

import net.morphismmc.jgdt.buildlogic.model.NativeTarget
import net.morphismmc.jgdt.buildlogic.model.PackagingMode
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

abstract class JgdtNativeExtension {
    /** Module key used for generated C ABI filenames (`jgdt_<mod>.h`, `jgdt_<mod>_jni.c`). Defaults to `project.name`. */
    abstract val moduleName: Property<String>
    abstract val libraryName: Property<String>
    abstract val nativePackage: Property<String>
    abstract val bindingsFile: RegularFileProperty
    abstract val targets: SetProperty<NativeTarget>
    abstract val packagingMode: Property<PackagingMode>
}
