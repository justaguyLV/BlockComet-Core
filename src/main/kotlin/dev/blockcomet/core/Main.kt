package dev.blockcomet.core

import java.nio.file.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "prepare" -> if (args.size >= 3) prepare(args) else usage()
        "runtime" -> if (args.size >= 3) println(JavaRuntime.install(args[1].toInt(), Platform.current(), Path.of(args[2]).toAbsolutePath())) else usage()
        "offline" -> if (args.size >= 2) println("${args[1]} ${Offline.uuid(args[1])}") else usage()
        else -> usage()
    }
}

private fun usage(): Nothing {
    System.err.println("usage:\n  prepare <version> <rootDir> [--no-assets]\n  runtime <javaMajor> <rootDir>\n  offline <name>")
    exitProcess(2)
}

private fun prepare(args: Array<String>) {
    val root = Path.of(args[2]).toAbsolutePath()
    val r = Engine.prepare(args[1], root, Platform.current(), withAssets = "--no-assets" !in args,
        base = { natives, index ->
            LaunchConfig(versionName = args[1], gameDir = root.resolve("game").toString(),
                assetsDir = root.resolve("assets").toString(), assetsIndex = index, nativesDir = natives)
        },
        onProgress = { d, t -> if (d % 100 == 0 || d == t) System.err.println("downloaded $d/$t") })
    println("java ${r.javaMajor}")
    println(r.command.joinToString(" "))
}
