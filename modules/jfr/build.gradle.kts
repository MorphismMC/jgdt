plugins {
    id("jgdt.java-library")
    id("jgdt.publish")
}

description = "Zero-dependency Java 8+ / 11+ Multi-Release JDK Flight Recorder (JFR) profiling bridge for jgdt"

dependencies {
    compileOnly(project(":modules:profiler"))

    testImplementation(project(":modules:profiler"))
}
