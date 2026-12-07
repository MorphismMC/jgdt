import net.morphismmc.jgdt.buildlogic.model.NativeTarget

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for NVIDIA NVTX3"

jgdtNative {
    targets.set(NativeTarget.WINDOWS_AND_LINUX)
}

dependencies {
    compileOnly(project(":modules:profiler"))
}
