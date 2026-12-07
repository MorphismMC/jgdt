import net.morphismmc.jgdt.buildlogic.model.NativeTarget

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for Microsoft WinPixEventRuntime (PIX)"

jgdtNative {
    targets.set(NativeTarget.WINDOWS)
}

dependencies {
    compileOnly(project(":modules:profiler"))
}
