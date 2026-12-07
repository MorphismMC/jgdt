import java.util.*

plugins {
    application
    id("jgdt.spotless")
}

val osName = System.getProperty("os.name", "").lowercase(Locale.ROOT)
val osArch = System.getProperty("os.arch", "").lowercase(Locale.ROOT)
val isArm64 = osArch == "aarch64" || osArch == "arm64"
val lwjgl3Natives = when {
    osName.contains("win") -> if (isArm64) "natives-windows-arm64" else "natives-windows"
    osName.contains("mac") || osName.contains("darwin") -> if (isArm64) "natives-macos-arm64" else "natives-macos"
    else -> if (isArm64) "natives-linux-arm64" else "natives-linux"
}

dependencies {
    implementation(project(":modules:renderdoc"))
    implementation(project(":modules:tracy"))
    implementation(project(":modules:nvtx"))
    implementation(project(":modules:jfr"))
    implementation(project(":modules:aftermath"))
    runtimeOnly(project(path = ":modules:tracy", configuration = "hostNativeRuntime"))

    implementation(libs.lwjgl3.core)
    implementation(libs.lwjgl3.glfw)
    implementation(libs.lwjgl3.vulkan)
    runtimeOnly("org.lwjgl:lwjgl:${libs.versions.lwjgl3.get()}:$lwjgl3Natives")
    runtimeOnly("org.lwjgl:lwjgl-glfw:${libs.versions.lwjgl3.get()}:$lwjgl3Natives")
}

tasks.named<JavaCompile>("compileJava") {
    options.release.set(8)
    options.encoding = "UTF-8"
}

application {
    mainClass.set("net.morphismmc.jgdt.samples.lwjgl3.Lwjgl3VulkanSample")
}

tasks.named<JavaExec>("run") {
    if (JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_24)) {
        jvmArgs("--enable-native-access=ALL-UNNAMED")
    }
    val localAftermathSdkDir = isolated.rootProject.projectDirectory.file(".local-sdks/aftermath").asFile
    if (localAftermathSdkDir.isDirectory && System.getProperty("jgdt.aftermath.path") == null) {
        systemProperty("jgdt.aftermath.path", localAftermathSdkDir.absolutePath)
    }
}
