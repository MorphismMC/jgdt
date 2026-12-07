import net.morphismmc.jgdt.buildlogic.model.NativeTarget

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ bindings for NVIDIA Nsight Aftermath GPU crash dumps"

jgdtNative {
    targets.set(NativeTarget.WINDOWS_AND_LINUX)
}

val localAftermathSdkDir = isolated.rootProject.projectDirectory.file(".local-sdks/aftermath").asFile
if (localAftermathSdkDir.isDirectory && System.getProperty("jgdt.aftermath.path") == null) {
    val sdkPath = localAftermathSdkDir.absolutePath
    tasks.named<Test>("test") {
        systemProperty("jgdt.aftermath.path", sdkPath)
    }
}
