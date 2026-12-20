package dev.blockcomet.core

import java.nio.file.Files
import java.nio.file.Path

object JavaRuntime {
    /** The Java major version a game version asks for (old versions do not say, they use 8). */
    fun major(v: VersionJson) = v.javaVersion?.majorVersion ?: 8

    fun adoptiumUrl(major: Int, p: Platform): String {
        val os = when (p.os) { "windows" -> "windows"; "osx" -> "mac"; else -> "linux" }
        val arch = when (p.arch) { "x86_64" -> "x64"; "arm64" -> "aarch64"; "x86" -> "x32"; else -> p.arch }
        return "https://api.adoptium.net/v3/binary/latest/$major/ga/$os/$arch/jre/hotspot/normal/eclipse"
    }

    fun javaBin(dir: Path, p: Platform): Path = when (p.os) {
        "windows" -> dir.resolve("bin/java.exe")
        "osx" -> dir.resolve("Contents/Home/bin/java")
        else -> dir.resolve("bin/java")
    }

    /** Installs a desktop JRE under <root>/runtime and returns its java binary. Android runtimes come from the Android shell. */
    fun install(major: Int, p: Platform, root: Path, dl: Downloader = Downloader()): Path {
        val dir = root.resolve("runtime/java-$major")
        val bin = javaBin(dir, p)
        if (Files.isExecutable(bin)) return bin
        require(p.os == "linux") { "automatic runtime install supports linux only for now" }
        val archive = root.resolve("runtime/java-$major.tar.gz")
        dl.fetch(Task(adoptiumUrl(major, p), archive, null))
        TarGz.extract(archive, dir, 1)
        Files.deleteIfExists(archive)
        check(Files.isExecutable(bin)) { "runtime installed but $bin is missing" }
        return bin
    }
}
