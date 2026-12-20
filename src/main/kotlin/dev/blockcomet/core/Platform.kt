package dev.blockcomet.core

/** The machine the game will run on, as Mojang's version rules see it. Android is "linux". */
data class Platform(val os: String, val arch: String, val features: Set<String> = emptySet()) {
    companion object {
        val ANDROID_ARM64 = Platform("linux", "arm64")

        fun current(): Platform {
            val name = System.getProperty("os.name").lowercase()
            val os = when {
                name.contains("win") -> "windows"
                name.contains("mac") -> "osx"
                else -> "linux"
            }
            val arch = when (val a = System.getProperty("os.arch").lowercase()) {
                "aarch64" -> "arm64"
                "amd64" -> "x86_64"
                "i386", "i686" -> "x86"
                else -> a
            }
            return Platform(os, arch)
        }
    }
}
