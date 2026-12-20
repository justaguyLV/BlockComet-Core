package dev.blockcomet.core

import java.nio.file.Path

class LaunchConfig(
    val versionName: String,
    val gameDir: String,
    val assetsDir: String,
    val assetsIndex: String,
    val nativesDir: String,
    val playerName: String = "Player",
    val uuid: String = "00000000-0000-0000-0000-000000000000",
    val accessToken: String = "0",
    val userType: String = "legacy",
    val versionType: String = "release",
    val width: Int? = null,
    val height: Int? = null,
    val launcherName: String = "BlockComet",
    val launcherVersion: String = "0.1",
    val extraJvm: List<String> = emptyList(),
)

object LaunchBuilder {
    fun classpath(v: VersionJson, p: Platform, librariesDir: Path, clientJar: Path, sep: String = ":"): String =
        (Libraries.resolve(v, p).filter { !it.native }.map { librariesDir.resolve(it.path).toString() } + clientJar.toString())
            .joinToString(sep)

    /** Everything after the java binary: JVM args, main class, game args. */
    fun build(v: VersionJson, cfg: LaunchConfig, p: Platform, classpath: String): List<String> {
        val plat = if (cfg.width != null) p.copy(features = p.features + "has_custom_resolution") else p
        val vars = mapOf(
            "auth_player_name" to cfg.playerName, "auth_uuid" to cfg.uuid, "auth_access_token" to cfg.accessToken,
            "auth_session" to cfg.accessToken, "user_type" to cfg.userType, "user_properties" to "{}",
            "version_name" to cfg.versionName, "version_type" to cfg.versionType, "game_directory" to cfg.gameDir,
            "assets_root" to cfg.assetsDir, "game_assets" to cfg.assetsDir, "assets_index_name" to cfg.assetsIndex,
            "natives_directory" to cfg.nativesDir, "classpath" to classpath,
            "launcher_name" to cfg.launcherName, "launcher_version" to cfg.launcherVersion,
            "resolution_width" to (cfg.width ?: 854).toString(), "resolution_height" to (cfg.height ?: 480).toString(),
        )
        fun expand(args: List<Arg>) = args.filter { Rules.allowed(it.rules, plat) }.flatMap { it.values }.map { subst(it, vars) }

        val jvm = v.arguments?.jvm?.let { expand(it) }
            ?: listOf("-Djava.library.path=\${natives_directory}", "-cp", "\${classpath}").map { subst(it, vars) }
        val game = v.arguments?.game?.let { expand(it) }
            ?: v.minecraftArguments?.trim()?.split(Regex("\\s+"))?.map { subst(it, vars) }
            ?: emptyList()
        return cfg.extraJvm + jvm + (v.mainClass ?: error("version has no main class")) + game
    }

    private fun subst(s: String, vars: Map<String, String>): String =
        Regex("\\$\\{([a-z_]+)\\}").replace(s) { vars[it.groupValues[1]] ?: it.value }
}
