package net.morphismmc.jgdt.buildlogic

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.BasePluginExtension

class JgdtBomPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        project.pluginManager.apply("java-platform")
        project.pluginManager.apply("base")

        val groupName = project.providers.gradleProperty("jgdt.group").orElse("net.morphismmc.jgdt").get()
        project.group = groupName

        project.extensions.configure(BasePluginExtension::class.java) {
            archivesName.convention("jgdt-${project.name}")
        }

        project.pluginManager.apply(JgdtPublishPlugin::class.java)
    }
}
