package dev.blockcomet.core

import java.nio.file.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.size < 3 || args[0] != "prepare") {
        System.err.println("usage: prepare <version> <rootDir> [--no-assets]")
        exitProcess(2)
    }
    val root = Path.of(args[2]).toAbsolutePath()
    val p = Platform.current()
    val r = Engine.prepare(args[1], root, p, withAssets = "--no-assets" !in args,
        base = { natives, index ->
            LaunchConfig(versionName = args[1], gameDir = root.resolve("game").toString(),
                assetsDir = root.resolve("assets").toString(), assetsIndex = index, nativesDir = natives)
        },
        onProgress = { d, t -> if (d % 100 == 0 || d == t) System.err.println("downloaded $d/$t") })
    println("java ${r.javaMajor}")
    println(r.command.joinToString(" "))
}
