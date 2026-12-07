import net.morphismmc.jgdt.buildlogic.model.NativeTarget

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for the RenderDoc in-application API"

jgdtNative {
    targets.set(NativeTarget.WINDOWS_AND_LINUX)
}
