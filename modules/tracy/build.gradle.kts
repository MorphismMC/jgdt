import net.morphismmc.jgdt.buildlogic.model.NativeTarget
import net.morphismmc.jgdt.buildlogic.model.PackagingMode

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for the Tracy Profiler"

jgdtNative {
    targets.set(NativeTarget.ALL)
    packagingMode.set(PackagingMode.CLASSIFIER)
}

dependencies {
    compileOnly(project(":modules:profiler"))
}
