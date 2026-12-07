pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "jgdt"

include(
    ":modules:bom",
    ":modules:renderdoc",
    ":modules:nvtx",
    ":modules:tracy",
    ":modules:itt",
    ":modules:pix",
    ":modules:signpost",
    ":modules:jfr",
    ":modules:aftermath",
    ":modules:profiler",
    ":samples:lwjgl2-opengl",
    ":samples:lwjgl3-vulkan",
)
