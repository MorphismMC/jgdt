import net.morphismmc.jgdt.buildlogic.model.NativeTarget

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for Intel Instrumentation and Tracing Technology (ITT)"

jgdtNative {
    targets.set(NativeTarget.ALL)
}

dependencies {
    compileOnly(project(":modules:profiler"))
}
