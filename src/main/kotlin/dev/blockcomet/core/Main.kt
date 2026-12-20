package dev.blockcomet.core

import java.nio.file.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "prepare" -> if (args.size >= 3) prepare(args) else usage()
        "runtime" -> if (args.size >= 3) println(JavaRuntime.install(args[1].toInt(), Platform.current(), java.nio.file.Paths.get(args[2]).toAbsolutePath())) else usage()
        "msdevice" -> if (args.size >= 2) msDevice(args[1]) else usage()
        "authlib" -> if (args.size >= 2) println(AuthlibInjector.ensure(java.nio.file.Paths.get(args[1]).toAbsolutePath())) else usage()
        "offline" -> if (args.size >= 2) println("${args[1]} ${Offline.account(args[1]).uuid}") else usage()
        else -> usage()
    }
}

private fun usage(): Nothing {
    System.err.println("usage:\n  prepare <version> <rootDir> [--no-assets]\n  runtime <javaMajor> <rootDir>\n  offline <name>\n  authlib <rootDir>")
    exitProcess(2)
}

private fun prepare(args: Array<String>) {
    val root = java.nio.file.Paths.get(args[2]).toAbsolutePath()
    val r = Engine.prepare(args[1], root, Platform.current(), withAssets = "--no-assets" !in args,
        base = { natives, index ->
            LaunchConfig(versionName = args[1], gameDir = root.resolve("game").toString(),
                assetsDir = root.resolve("assets").toString(), assetsIndex = index, nativesDir = natives)
        },
        onProgress = { d, t -> if (d % 100 == 0 || d == t) System.err.println("downloaded $d/$t") })
    println("java ${r.javaMajor}")
    println(r.command.joinToString(" "))
}

/** Asks Microsoft for a device code with the given client id, to check that the id works with this sign-in flow. */
private fun msDevice(clientId: String) {
    try {
        val dc = MicrosoftAuth(clientId).startDeviceFlow()
        println("device code OK, sign-in page: ${dc.verificationUri}")
    } catch (e: AuthException) {
        println("device code FAILED: ${e.message}")
        exitProcess(1)
    }
}
