package net.morphismmc.jgdt.buildlogic.model

import java.util.Locale

enum class OsFamily {
    WINDOWS,
    LINUX,
    MACOS,
}

enum class PackagingMode {
    EMBEDDED,
    CLASSIFIER,
}

enum class NativeTarget(
    val classifier: String,
    val zigTriple: String,
    val zigHostKey: String,
    val libPrefix: String,
    val libSuffix: String,
    val osFamily: OsFamily,
) {
    WINDOWS_X86_64("windows-x86_64", "x86_64-windows-gnu", "x86_64-windows", "", ".dll", OsFamily.WINDOWS),
    WINDOWS_AARCH64("windows-aarch64", "aarch64-windows-gnu", "aarch64-windows", "", ".dll", OsFamily.WINDOWS),
    LINUX_X86_64("linux-x86_64", "x86_64-linux-gnu.2.17", "x86_64-linux", "lib", ".so", OsFamily.LINUX),
    LINUX_AARCH64("linux-aarch64", "aarch64-linux-gnu.2.17", "aarch64-linux", "lib", ".so", OsFamily.LINUX),
    MACOS_X86_64("macos-x86_64", "x86_64-macos", "x86_64-macos", "lib", ".dylib", OsFamily.MACOS),
    MACOS_AARCH64("macos-aarch64", "aarch64-macos", "aarch64-macos", "lib", ".dylib", OsFamily.MACOS),
    ;

    fun libraryFileName(baseName: String): String = "$libPrefix$baseName$libSuffix"

    fun taskNameSuffix(): String = classifier
        .split('-', '_')
        .joinToString("") { part ->
            part.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        }

    companion object {
        val ALL: Set<NativeTarget> = entries.toSet()

        val WINDOWS: Set<NativeTarget> = setOf(WINDOWS_X86_64, WINDOWS_AARCH64)

        val MACOS: Set<NativeTarget> = setOf(MACOS_X86_64, MACOS_AARCH64)

        val WINDOWS_AND_LINUX: Set<NativeTarget> = setOf(
            WINDOWS_X86_64,
            WINDOWS_AARCH64,
            LINUX_X86_64,
            LINUX_AARCH64,
        )

        fun currentHost(): NativeTarget? {
            val osName = System.getProperty("os.name", "").lowercase(Locale.ROOT)
            val osArch = System.getProperty("os.arch", "").lowercase(Locale.ROOT)
            val isArm64 = osArch == "aarch64" || osArch == "arm64"
            val isX64 = osArch == "amd64" || osArch == "x86_64" || osArch == "x64"
            if (!isArm64 && !isX64) {
                return null
            }
            return when {
                osName.contains("win") -> if (isArm64) WINDOWS_AARCH64 else WINDOWS_X86_64
                osName.contains("mac") || osName.contains("darwin") -> if (isArm64) MACOS_AARCH64 else MACOS_X86_64
                osName.contains("nux") || osName.contains("nix") -> if (isArm64) LINUX_AARCH64 else LINUX_X86_64
                else -> null
            }
        }
    }
}
