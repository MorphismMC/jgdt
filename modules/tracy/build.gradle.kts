import net.morphismmc.jgdt.buildlogic.model.NativeTarget
import net.morphismmc.jgdt.buildlogic.model.PackagingMode

plugins {
    id("jgdt.zig-jni")
    id("jgdt.publish")
}

val upstreamVersion = findProperty("tracy.upstreamVersion")?.toString()
    ?: error("Missing tracy.upstreamVersion property")
val baseVersion = version.toString()
version = if (baseVersion.startsWith("$upstreamVersion-")) {
    baseVersion
} else {
    "$upstreamVersion-$baseVersion"
}

description = "Zero-dependency Java 8+ bindings for the Tracy Profiler"

jgdtNative {
    targets.set(NativeTarget.ALL)
    packagingMode.set(PackagingMode.CLASSIFIER)
}

dependencies {
    compileOnly(project(":modules:profiler"))
}
