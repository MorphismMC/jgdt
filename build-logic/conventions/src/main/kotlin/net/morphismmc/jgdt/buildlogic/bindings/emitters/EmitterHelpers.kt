package net.morphismmc.jgdt.buildlogic.bindings.emitters

import net.morphismmc.jgdt.buildlogic.bindings.BindingsModel

internal fun StringBuilder.emitPostLoadHook(model: BindingsModel, indent: String) {
    val prop = model.postLoadProperty ?: return
    appendLine("${indent}if (ok) {")
    appendLine("$indent    String override = System.getProperty(\"$prop\");")
    appendLine("$indent    if (override != null && !override.trim().isEmpty()) {")
    appendLine("$indent        ${model.postLoadMethod}(override.trim());")
    appendLine("$indent    }")
    appendLine("${indent}}")
}
