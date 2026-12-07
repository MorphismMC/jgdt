package net.morphismmc.jgdt.buildlogic

import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.Directory
import org.gradle.api.plugins.BasePluginExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.javadoc.Javadoc
import org.gradle.api.tasks.testing.Test
import org.gradle.external.javadoc.StandardJavadocDocletOptions
import org.gradle.jvm.tasks.Jar
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService

class JgdtJavaLibraryPlugin : Plugin<Project> {

    companion object {
        private const val TEST_MRJAR_REWIRED_PROP = "jgdt.internal.testMrJarRewired"

        private fun mrJarConfiguredProp(releaseVersion: Int): String =
            "jgdt.internal.java${releaseVersion}Configured"

        internal fun registerJava25Sources(project: Project, dir: Provider<Directory>) {
            val compileJava25 = ensureMrJarVersionSetup(project, 25)
            compileJava25.configure {
                source(dir)
            }
            project.tasks.named("sourcesJar", Jar::class.java) {
                into("META-INF/versions/25") {
                    from(dir)
                }
            }
        }

        private fun ensureMrJarVersionSetup(project: Project, releaseVersion: Int): TaskProvider<JavaCompile> {
            val prop = mrJarConfiguredProp(releaseVersion)
            val taskName = "compileJava$releaseVersion"
            if (project.extensions.extraProperties.has(prop)) {
                return project.tasks.named(taskName, JavaCompile::class.java)
            }
            project.extensions.extraProperties.set(prop, true)

            val compileJavaTask = project.tasks.named("compileJava", JavaCompile::class.java)
            // Bind MRJAR version compilation to a JDK 25 toolchain so the Gradle JVM version
            // does not decide whether the JAR silently ships without META-INF/versions/<ver>.
            val toolchainCompiler = project.extensions.getByType(JavaToolchainService::class.java)
                .compilerFor {
                    languageVersion.set(JavaLanguageVersion.of(25))
                }

            val versionSourceDir = project.file("src/main/java$releaseVersion")
            val compileVersion = project.tasks.register(taskName, JavaCompile::class.java) {
                javaCompiler.set(toolchainCompiler)
                if (versionSourceDir.isDirectory) {
                    source(project.fileTree(versionSourceDir))
                }
                destinationDirectory.set(project.layout.buildDirectory.dir("classes/java/java$releaseVersion"))
                classpath = project.files(
                    compileJavaTask.flatMap { it.destinationDirectory },
                    project.configurations.named("compileClasspath"),
                )
                options.release.set(releaseVersion)
                options.encoding = "UTF-8"
                dependsOn(compileJavaTask)
            }

            val jarTask = project.tasks.named("jar", Jar::class.java) {
                dependsOn(compileVersion)
                into("META-INF/versions/$releaseVersion") {
                    from(compileVersion.flatMap { it.destinationDirectory })
                }
                manifest {
                    attributes(mapOf("Multi-Release" to "true"))
                }
            }

            if (versionSourceDir.isDirectory) {
                project.tasks.named("sourcesJar", Jar::class.java) {
                    into("META-INF/versions/$releaseVersion") {
                        from(versionSourceDir)
                    }
                }
            }

            if (!project.extensions.extraProperties.has(TEST_MRJAR_REWIRED_PROP)) {
                project.extensions.extraProperties.set(TEST_MRJAR_REWIRED_PROP, true)
                val mainClassesDirs = project.extensions.getByType(SourceSetContainer::class.java)
                    .named("main").get().output.classesDirs
                project.tasks.named("test", Test::class.java) {
                    dependsOn(jarTask)
                    classpath = classpath.minus(mainClassesDirs).plus(project.files(jarTask.flatMap { it.archiveFile }))
                }
            }

            return compileVersion
        }
    }

    override fun apply(project: Project) {
        project.pluginManager.apply("java-library")
        project.pluginManager.apply(JgdtSpotlessPlugin::class.java)

        val groupName = project.providers.gradleProperty("jgdt.group").orElse("net.morphismmc.jgdt").get()
        project.group = groupName

        project.extensions.configure(BasePluginExtension::class.java) {
            archivesName.convention("jgdt-${project.name}")
        }

        project.extensions.configure(JavaPluginExtension::class.java) {
            withSourcesJar()
            withJavadocJar()
        }

        val libsCatalog = project.extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        project.dependencies.add("testImplementation", libsCatalog.findLibrary("junit-jupiter").get())
        project.dependencies.add("testRuntimeOnly", libsCatalog.findLibrary("junit-platform-launcher").get())

        project.tasks.named("compileJava", JavaCompile::class.java) {
            options.release.set(8)
            options.encoding = "UTF-8"
            options.headerOutputDirectory.set(project.layout.buildDirectory.dir("generated/jni-headers"))
        }

        project.tasks.named("compileTestJava", JavaCompile::class.java) {
            options.release.set(8)
            options.encoding = "UTF-8"
        }

        project.tasks.named("jar", Jar::class.java) {
            manifest {
                attributes(mapOf("Automatic-Module-Name" to "$groupName.${project.name}"))
            }
        }

        project.tasks.withType(Javadoc::class.java).configureEach {
            options.encoding = "UTF-8"
            val stdOpts = options as? StandardJavadocDocletOptions
            if (stdOpts != null) {
                stdOpts.charSet("UTF-8")
                stdOpts.docEncoding("UTF-8")
                stdOpts.addStringOption("Xdoclint:all,-missing", "-quiet")
                if (JavaVersion.current().isJava9Compatible) {
                    stdOpts.addBooleanOption("html5", true)
                }
            }
        }

        val rootDir = project.isolated.rootProject.projectDirectory
        project.tasks.withType(Jar::class.java).configureEach {
            isPreserveFileTimestamps = false
            isReproducibleFileOrder = true
            into("META-INF") {
                from(rootDir.file("LICENSE"), rootDir.file("NOTICE"))
            }
        }

        if (project.file("src/main/java11").isDirectory) {
            ensureMrJarVersionSetup(project, 11)
        }
        if (project.file("src/main/java25").isDirectory) {
            ensureMrJarVersionSetup(project, 25)
        }
        configureTestLauncher(project)
    }

    private fun configureTestLauncher(project: Project) {
        val testJavaVersion = project.providers.gradleProperty("jgdt.testJavaVersion")
            .orNull
            ?.toIntOrNull()

        project.tasks.withType(Test::class.java).configureEach {
            useJUnitPlatform()
            if (testJavaVersion != null && testJavaVersion != JavaVersion.current().majorVersion.toInt()) {
                javaLauncher.set(
                    project.extensions.getByType(JavaToolchainService::class.java).launcherFor {
                        languageVersion.set(JavaLanguageVersion.of(testJavaVersion))
                    }
                )
            }
            val testJvmIs24Plus = testJavaVersion?.let { it >= 24 }
                ?: JavaVersion.current().isCompatibleWith(JavaVersion.VERSION_24)
            if (testJvmIs24Plus) {
                jvmArgs("--enable-native-access=ALL-UNNAMED")
            }
        }
    }
}
