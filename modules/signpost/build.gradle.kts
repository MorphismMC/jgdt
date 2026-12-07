import net.morphismmc.jgdt.buildlogic.model.NativeTarget

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for Apple os_signpost (macOS Instruments)"

jgdtNative {
    targets.set(NativeTarget.MACOS)
}

dependencies {
    compileOnly(project(":modules:profiler"))

    testImplementation(project(":modules:profiler"))
}
