plugins {
    `kotlin-dsl`
}

gradlePlugin {
    plugins {
        register("jgdtBom") {
            id = "jgdt.bom"
            implementationClass = "net.morphismmc.jgdt.buildlogic.JgdtBomPlugin"
        }
        register("jgdtJavaLibrary") {
            id = "jgdt.java-library"
            implementationClass = "net.morphismmc.jgdt.buildlogic.JgdtJavaLibraryPlugin"
        }
        register("jgdtPublish") {
            id = "jgdt.publish"
            implementationClass = "net.morphismmc.jgdt.buildlogic.JgdtPublishPlugin"
        }
        register("jgdtSpotless") {
            id = "jgdt.spotless"
            implementationClass = "net.morphismmc.jgdt.buildlogic.JgdtSpotlessPlugin"
        }
        register("jgdtZigJni") {
            id = "jgdt.zig-jni"
            implementationClass = "net.morphismmc.jgdt.buildlogic.JgdtZigJniPlugin"
        }
    }
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    implementation(libs.spotless.gradle.plugin)
    implementation(libs.openjavaformat.gradle.plugin)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}
