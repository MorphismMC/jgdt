package net.morphismmc.jgdt.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.BasePluginExtension
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.plugins.signing.SigningExtension

class JgdtPublishPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        project.pluginManager.apply("maven-publish")
        project.pluginManager.apply("signing")

        val groupName = project.providers.gradleProperty("jgdt.group").orElse("net.morphismmc.jgdt").get()
        if (project.group.toString().isBlank() || project.group.toString() == "unspecified") {
            project.group = groupName
        }

        project.afterEvaluate {
            val resolvedArtifactId = project.extensions.findByType(BasePluginExtension::class.java)
                ?.archivesName?.orNull ?: "jgdt-${project.name}"
            val projectDesc = project.description ?: "Java Graphics Debugging Toolkit module"
            val mavenUrl = firstNonBlank(
                project,
                "mavenRepoUrl" to "MAVEN_REPO_URL",
                "jgdt.mavenUrl" to "JGDT_MAVEN_URL",
            )
            val componentName = when {
                project.plugins.hasPlugin("java") -> "java"
                project.plugins.hasPlugin("java-platform") -> "javaPlatform"
                else -> null
            }

            project.extensions.configure(PublishingExtension::class.java) {
                if (componentName != null) {
                    publications {
                        create("mavenJava", MavenPublication::class.java) {
                            from(project.components.getByName(componentName))
                            artifactId = resolvedArtifactId
                            pom {
                                name.set(resolvedArtifactId)
                                description.set(projectDesc)
                                url.set("https://github.com/morphismx/jgdt")
                                licenses {
                                    license {
                                        name.set("The Apache License, Version 2.0")
                                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                                        distribution.set("repo")
                                    }
                                }
                                developers {
                                    developer {
                                        id.set("morphismmc")
                                        name.set("MorphismMC")
                                    }
                                }
                                scm {
                                    connection.set("scm:git:https://github.com/morphismx/jgdt.git")
                                    developerConnection.set("scm:git:ssh://git@github.com/morphismx/jgdt.git")
                                    url.set("https://github.com/morphismx/jgdt")
                                }
                            }
                        }
                    }
                }

                if (mavenUrl != null) {
                    repositories {
                        maven {
                            name = "privateMaven"
                            url = project.uri(mavenUrl)
                            val user = firstNonBlank(
                                project,
                                "mavenRepoUsername" to "MAVEN_REPO_USERNAME",
                                "jgdt.mavenUsername" to "JGDT_MAVEN_USERNAME",
                            )
                            val pass = firstNonBlank(
                                project,
                                "mavenRepoPassword" to "MAVEN_REPO_PASSWORD",
                                "jgdt.mavenPassword" to "JGDT_MAVEN_PASSWORD",
                            )
                            if (user != null && pass != null) {
                                credentials {
                                    username = user
                                    password = pass
                                }
                            }
                        }
                    }
                }
            }

            val inMemoryKey = project.providers.gradleProperty("signingInMemoryKey")
                .orElse(project.providers.environmentVariable("ORG_GRADLE_PROJECT_signingInMemoryKey"))
                .orNull
                ?.takeIf { it.isNotBlank() }
            val keyId = project.providers.gradleProperty("signing.keyId")
                .orNull
                ?.takeIf { it.isNotBlank() }
            if (inMemoryKey != null || keyId != null) {
                project.extensions.configure(SigningExtension::class.java) {
                    if (inMemoryKey != null) {
                        val inMemoryPassword = project.providers.gradleProperty("signingInMemoryKeyPassword")
                            .orElse(project.providers.environmentVariable("ORG_GRADLE_PROJECT_signingInMemoryKeyPassword"))
                            .orNull ?: ""
                        useInMemoryPgpKeys(inMemoryKey, inMemoryPassword)
                    }
                    sign(
                        project.extensions.getByType(PublishingExtension::class.java)
                            .publications.getByName("mavenJava")
                    )
                }
            }
        }
    }

    private fun firstNonBlank(project: Project, vararg pairs: Pair<String, String>): String? {
        for ((prop, env) in pairs) {
            val value = project.providers.gradleProperty(prop)
                .orElse(project.providers.environmentVariable(env))
                .orNull
                ?.takeIf { it.isNotBlank() }
            if (value != null) {
                return value
            }
        }
        return null
    }
}
